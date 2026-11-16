package tsbridge

import (
	"context"
	"fmt"
	"io"
	"net"
	"strconv"
	"sync"
	"time"
)

// A forward is a loopback TCP listener whose connections are relayed, byte for byte, to a
// tailnet host:port through the node. Unlike the HTTP proxy it needs no proxy support from the
// caller and carries WebSockets, which is what lets an Android WebView open a Home Assistant
// running on the tailnet. Loopback is shared by every app on the phone and a forward has no
// credential of its own, so it is only as safe as the service behind it (Home Assistant has its
// own login); it binds 127.0.0.1 only, accepts tailnet targets only, and is torn down by
// [StopForward] or when the node stops.

type dialFunc func(ctx context.Context, network, addr string) (net.Conn, error)

type forward struct {
	ln    net.Listener
	mu    sync.Mutex
	conns map[net.Conn]struct{}
}

var (
	fwMu     sync.Mutex
	forwards = map[string]*forward{}
)

// Forward returns "127.0.0.1:port": connections to it are relayed to target ("host:port")
// over the tailnet. Calling it again with the same target returns the same address. The node
// must be started; target must be a tailnet host (see checkTailnetHost) with a numeric port.
func Forward(target string) (string, error) {
	host, portStr, err := net.SplitHostPort(target)
	if err != nil {
		return "", fmt.Errorf("forward target %q is not host:port: %w", target, err)
	}
	if p, err := strconv.Atoi(portStr); err != nil || p < 1 || p > 65535 {
		return "", fmt.Errorf("forward target %q has a bad port", target)
	}
	if err := checkTailnetHost(host); err != nil {
		return "", err
	}
	mu.Lock()
	s := srv
	mu.Unlock()
	if s == nil {
		return "", fmt.Errorf("tailnet node is not running")
	}
	fwMu.Lock()
	defer fwMu.Unlock()
	if f, ok := forwards[target]; ok {
		return f.ln.Addr().String(), nil
	}
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		return "", err
	}
	f := &forward{ln: ln, conns: map[net.Conn]struct{}{}}
	forwards[target] = f
	go f.serve(s.Dial, target)
	logBuf.logf("forward: %s -> %s", ln.Addr(), target)
	return ln.Addr().String(), nil
}

// StopForward closes the forward for target, if any, and any connection still using it.
func StopForward(target string) {
	fwMu.Lock()
	f := forwards[target]
	delete(forwards, target)
	fwMu.Unlock()
	if f != nil {
		f.close()
	}
}

// stopAllForwards is called when the node stops.
func stopAllForwards() {
	fwMu.Lock()
	all := forwards
	forwards = map[string]*forward{}
	fwMu.Unlock()
	for _, f := range all {
		f.close()
	}
}

func (f *forward) close() {
	f.ln.Close()
	f.mu.Lock()
	defer f.mu.Unlock()
	for c := range f.conns {
		c.Close()
	}
}

func (f *forward) track(c net.Conn, add bool) {
	f.mu.Lock()
	defer f.mu.Unlock()
	if add {
		f.conns[c] = struct{}{}
	} else {
		delete(f.conns, c)
	}
}

func (f *forward) serve(dial dialFunc, target string) {
	for {
		c, err := f.ln.Accept()
		if err != nil {
			return // listener closed
		}
		go f.relay(c, dial, target)
	}
}

func (f *forward) relay(local net.Conn, dial dialFunc, target string) {
	f.track(local, true)
	defer f.track(local, false)
	defer local.Close()
	ctx, cancel := context.WithTimeout(context.Background(), 30*time.Second)
	remote, err := dial(ctx, "tcp", target)
	cancel()
	if err != nil {
		logBuf.logf("forward: dial %s failed: %v", target, err)
		return
	}
	f.track(remote, true)
	defer f.track(remote, false)
	defer remote.Close()

	done := make(chan struct{}, 2)
	pipe := func(dst, src net.Conn) {
		io.Copy(dst, src)
		// Pass the end-of-stream on, but keep the other direction open until it ends too.
		if cw, ok := dst.(interface{ CloseWrite() error }); ok {
			cw.CloseWrite()
		} else {
			dst.Close()
		}
		done <- struct{}{}
	}
	go pipe(remote, local)
	go pipe(local, remote)
	<-done
	<-done
}

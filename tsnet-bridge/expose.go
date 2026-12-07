package tsbridge

import (
	"context"
	"fmt"
	"net"
	"strconv"
)

// Expose is the reverse of [Forward]: it makes a loopback service of this app reachable on the
// tailnet. The node listens on tailnet port `port` and relays each connection to 127.0.0.1:port,
// so a peer can reach the local API server at <tailnet-ip>:port with no VPN slot and no
// LAN. The target is always loopback and the port is the same on both sides; nothing else on the
// phone can be reached this way.
//
// Every tailnet connection arrives at the service from 127.0.0.1, so the service must authenticate
// callers itself (the API server demands its bearer token) and must not treat loopback as trusted.
//
// Calling Expose again for a port that is already exposed is a no-op. The node must be running
// (state Running); Expose fails otherwise and the caller retries later.

var exposed = map[int]*forward{} // guarded by fwMu

func Expose(port int) error {
	if port < 1024 || port > 65535 {
		return fmt.Errorf("expose: port %d is outside 1024-65535", port)
	}
	mu.Lock()
	s := srv
	mu.Unlock()
	if s == nil {
		return fmt.Errorf("tailnet node is not running")
	}
	fwMu.Lock()
	defer fwMu.Unlock()
	if _, ok := exposed[port]; ok {
		return nil
	}
	ln, err := s.Listen("tcp", ":"+strconv.Itoa(port))
	if err != nil {
		return err
	}
	f := &forward{ln: ln, conns: map[net.Conn]struct{}{}}
	exposed[port] = f
	target := net.JoinHostPort("127.0.0.1", strconv.Itoa(port))
	go f.serve(func(ctx context.Context, network, _ string) (net.Conn, error) {
		return (&net.Dialer{}).DialContext(ctx, network, target) // always loopback, whatever the caller asked
	}, target)
	logBuf.logf("expose: tailnet :%d -> %s", port, target)
	return nil
}

// StopExpose closes the tailnet listener for port, if any, and any connection still using it.
func StopExpose(port int) {
	fwMu.Lock()
	f := exposed[port]
	delete(exposed, port)
	fwMu.Unlock()
	if f != nil {
		f.close()
	}
}

// stopAllExposed is called when the node stops.
func stopAllExposed() {
	fwMu.Lock()
	all := exposed
	exposed = map[int]*forward{}
	fwMu.Unlock()
	for _, f := range all {
		f.close()
	}
}

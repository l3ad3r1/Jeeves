package tsbridge

import (
	"context"
	"io"
	"net"
	"testing"
	"time"
)

func TestForwardRelaysBothWaysAndStops(t *testing.T) {
	echo, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	defer echo.Close()
	go func() {
		for {
			c, err := echo.Accept()
			if err != nil {
				return
			}
			go func() { defer c.Close(); io.Copy(c, c) }()
		}
	}()

	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	f := &forward{ln: ln, conns: map[net.Conn]struct{}{}}
	var dialed string
	go f.serve(func(ctx context.Context, network, addr string) (net.Conn, error) {
		dialed = addr
		return (&net.Dialer{}).DialContext(ctx, network, echo.Addr().String())
	}, "op8.example.ts.net:8123")

	c, err := net.Dial("tcp", ln.Addr().String())
	if err != nil {
		t.Fatal(err)
	}
	defer c.Close()
	c.SetDeadline(time.Now().Add(5 * time.Second))
	if _, err := c.Write([]byte("ping")); err != nil {
		t.Fatal(err)
	}
	buf := make([]byte, 4)
	if _, err := io.ReadFull(c, buf); err != nil || string(buf) != "ping" {
		t.Fatalf("echo = %q, %v", buf, err)
	}
	if dialed != "op8.example.ts.net:8123" {
		t.Errorf("dialed %q", dialed)
	}

	f.close()
	if _, err := c.Read(buf); err == nil {
		t.Error("open connection survived close")
	}
	if _, err := net.DialTimeout("tcp", ln.Addr().String(), time.Second); err == nil {
		t.Error("listener still accepting after close")
	}
}

func TestForwardRejectsBadTargets(t *testing.T) {
	for _, target := range []string{
		"example.com:8123",       // not a tailnet host
		"192.168.1.5:8123",       // LAN address
		"op8.example.ts.net",     // no port
		"op8.example.ts.net:0",   // bad port
		"op8.example.ts.net:abc", // bad port
		"127.0.0.1:22",           // loopback is not a tailnet host
	} {
		if addr, err := Forward(target); err == nil {
			t.Errorf("Forward(%q) = %q, want error", target, addr)
		}
	}
	// A valid target still needs a running node.
	if _, err := Forward("op8.example.ts.net:8123"); err == nil {
		t.Error("Forward with no node should fail")
	}
}

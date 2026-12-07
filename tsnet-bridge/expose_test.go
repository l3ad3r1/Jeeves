package tsbridge

import "testing"

func TestExposeRejectsBadPortsAndStoppedNode(t *testing.T) {
	for _, p := range []int{0, 80, 1023, 65536} {
		if err := Expose(p); err == nil {
			t.Errorf("Expose(%d) accepted a port outside 1024-65535", p)
		}
	}
	if err := Expose(8642); err == nil {
		t.Error("Expose succeeded with no running node")
	}
	StopExpose(8642) // no-op, must not panic
	stopAllExposed()
}

//go:build linux

package tvbox

import (
	"encoding/binary"
	"net"
	"unsafe"

	"golang.org/x/sys/unix"
)

// multicastIfacesLinux enumerates up, non-loopback IPv4 interfaces via
// SIOCGIFCONF / SIOCGIFFLAGS ioctls as a fallback on Android 11+, where
// SELinux blocks the netlink socket behind net.Interfaces (b/155595000).
func multicastIfacesFallback() []*net.Interface {
	fd, err := unix.Socket(unix.AF_INET, unix.SOCK_DGRAM|unix.SOCK_CLOEXEC, 0)
	if err != nil {
		return nil
	}
	defer unix.Close(fd)

	reqSize := unix.IFNAMSIZ + max(16, 3*int(unsafe.Sizeof(uintptr(0))))
	buf := make([]byte, 64*reqSize)
	conf := struct {
		len int32
		buf unsafe.Pointer
	}{int32(len(buf)), unsafe.Pointer(&buf[0])}
	if _, _, errno := unix.Syscall(unix.SYS_IOCTL, uintptr(fd), unix.SIOCGIFCONF, uintptr(unsafe.Pointer(&conf))); errno != 0 {
		return nil
	}

	seen := map[string]bool{}
	var out []*net.Interface
	for off := 0; off+reqSize <= int(conf.len); off += reqSize {
		req := buf[off : off+reqSize]
		name := unix.ByteSliceToString(req[:unix.IFNAMSIZ])
		if name == "" || seen[name] {
			continue
		}
		sa := req[unix.IFNAMSIZ:]
		if binary.NativeEndian.Uint16(sa) != unix.AF_INET {
			continue
		}
		ip := net.IPv4(sa[4], sa[5], sa[6], sa[7])
		if ip.IsLoopback() {
			continue
		}
		seen[name] = true
		ifi, err := net.InterfaceByName(name)
		if err != nil || ifi == nil {
			continue
		}
		if ifi.Flags&net.FlagUp != 0 && ifi.Flags&net.FlagLoopback == 0 && ifi.Flags&net.FlagPointToPoint == 0 {
			out = append(out, ifi)
		}
	}
	return out
}

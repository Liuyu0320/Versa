//go:build !linux

package tvbox

import "net"

func multicastIfacesFallback() []*net.Interface { return nil }

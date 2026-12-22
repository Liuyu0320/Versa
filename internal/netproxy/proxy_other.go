//go:build ios || (!darwin && !windows)

package netproxy

func readSystemProxies() systemProxies { return systemProxies{} }

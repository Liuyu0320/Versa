//go:build !windows

package netproxy

import "os/exec"

const mihomoBinaryName = "mihomo"

func hideMihomoWindow(cmd *exec.Cmd) {}

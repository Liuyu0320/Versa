//go:build windows

package netproxy

import (
	"os/exec"
	"syscall"
)

const mihomoBinaryName = "mihomo.exe"

func hideMihomoWindow(cmd *exec.Cmd) {
	cmd.SysProcAttr = &syscall.SysProcAttr{
		HideWindow:    true,
		CreationFlags: 0x08000000, // CREATE_NO_WINDOW
	}
}

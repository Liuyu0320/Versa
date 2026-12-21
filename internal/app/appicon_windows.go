//go:build windows

package app

import (
	"os"
	"sync"
	"syscall"
	"unsafe"
)

var (
	iconUser32               = syscall.NewLazyDLL("user32.dll")
	procEnumWindows          = iconUser32.NewProc("EnumWindows")
	procGetWindowThreadPID   = iconUser32.NewProc("GetWindowThreadProcessId")
	procIsWindowVisible      = iconUser32.NewProc("IsWindowVisible")
	procSendMessageW         = iconUser32.NewProc("SendMessageW")
	procCreateIconFromResEx  = iconUser32.NewProc("CreateIconFromResourceEx")
	procDestroyIcon          = iconUser32.NewProc("DestroyIcon")

	appIconMu     sync.Mutex
	appIconBigH   uintptr
	appIconSmallH uintptr
)

const (
	wmSetIcon = 0x0080
	iconSmall = 0
	iconBig   = 1
)

func createHIconFromPNG(pngData []byte, size int) uintptr {
	if len(pngData) == 0 {
		return 0
	}
	// Windows Vista+ CreateIconFromResourceEx accepts raw PNG bytes directly
	// when fIcon=1 and dwVer=0x00030000.
	h, _, _ := procCreateIconFromResEx.Call(
		uintptr(unsafe.Pointer(&pngData[0])),
		uintptr(len(pngData)),
		1,          // fIcon = TRUE
		0x00030000, // dwVer
		uintptr(size),
		uintptr(size),
		0, // LR_DEFAULTCOLOR
	)
	return h
}

func setNativeAppIconPNG(pngData []byte) {
	if len(pngData) == 0 {
		return
	}
	bigH := createHIconFromPNG(pngData, 64)
	smallH := createHIconFromPNG(pngData, 32)
	if bigH == 0 && smallH == 0 {
		return
	}
	pid := uint32(os.Getpid())
	cb := syscall.NewCallback(func(hwnd uintptr, _ uintptr) uintptr {
		var winPID uint32
		procGetWindowThreadPID.Call(hwnd, uintptr(unsafe.Pointer(&winPID)))
		if winPID == pid {
			vis, _, _ := procIsWindowVisible.Call(hwnd)
			if vis != 0 {
				if bigH != 0 {
					procSendMessageW.Call(hwnd, wmSetIcon, iconBig, bigH)
				}
				if smallH != 0 {
					procSendMessageW.Call(hwnd, wmSetIcon, iconSmall, smallH)
				}
			}
		}
		return 1
	})
	procEnumWindows.Call(cb, 0)

	appIconMu.Lock()
	oldBig, oldSmall := appIconBigH, appIconSmallH
	appIconBigH, appIconSmallH = bigH, smallH
	appIconMu.Unlock()
	if oldBig != 0 {
		procDestroyIcon.Call(oldBig)
	}
	if oldSmall != 0 {
		procDestroyIcon.Call(oldSmall)
	}
}

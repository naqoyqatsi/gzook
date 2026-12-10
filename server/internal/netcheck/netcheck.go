// Package netcheck tells public addresses from internal ones.
package netcheck

import (
	"errors"
	"net"
	"net/netip"
	"syscall"
)

// Shared address space of carrier networks (RFC 6598).
var carrierNAT = netip.MustParsePrefix("100.64.0.0/10")

// Public reports whether ip belongs to the public internet.
func Public(ip netip.Addr) bool {
	ip = ip.Unmap()
	return ip.IsGlobalUnicast() && !ip.IsPrivate() && !carrierNAT.Contains(ip)
}

// DialControl makes a net.Dialer refuse addresses that aren't public. The check
// runs after name resolution.
func DialControl(_, address string, _ syscall.RawConn) error {
	host, _, err := net.SplitHostPort(address)
	if err != nil {
		return err
	}
	ip, err := netip.ParseAddr(host)
	if err != nil {
		return err
	}
	if !Public(ip) {
		return errors.New("address is not public")
	}
	return nil
}

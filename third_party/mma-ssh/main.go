// MMA SSH tunnel: a minimal SSH dynamic-forward client (ssh -D) shipped as libssh.so.
//
// It dials the user's SSH server once, then serves a local SOCKS5 (TCP CONNECT, no-auth —
// loopback only) whose every connection becomes a direct-tcpip channel over that SSH
// session. Host keys are pinned TOFU-style in a known_hosts-style file: the first connect
// writes the key, any later mismatch aborts with HOST KEY MISMATCH.
//
// Written in-repo on purpose (like urnetwork-core): no third-party source, tiny, auditable.
package main

import (
	"bytes"
	"encoding/base64"
	"flag"
	"fmt"
	"io"
	"net"
	"os"
	"sync"
	"time"

	"golang.org/x/crypto/ssh"
)

func main() {
	listen := flag.String("l", "127.0.0.1:1080", "local SOCKS5 listen address")
	server := flag.String("s", "", "ssh server host:port")
	user := flag.String("u", "", "ssh user")
	password := flag.String("p", "", "ssh password")
	keyFile := flag.String("i", "", "path to an unencrypted private key")
	known := flag.String("known", "", "known_hosts-style file for TOFU host-key pinning")
	flag.Parse()

	if *server == "" || *user == "" {
		fmt.Fprintln(os.Stderr, "usage: libssh.so -s host:port -u user [-p pass | -i key] [-known file] [-l addr]")
		os.Exit(2)
	}

	var auth []ssh.AuthMethod
	switch {
	case *keyFile != "":
		data, err := os.ReadFile(*keyFile)
		if err != nil {
			fatal("read key: " + err.Error())
		}
		key, err := ssh.ParsePrivateKey(data)
		if err != nil {
			fatal("parse key (encrypted keys need to be converted to an unencrypted form): " + err.Error())
		}
		auth = []ssh.AuthMethod{ssh.PublicKeys(key)}
	case *password != "":
		auth = []ssh.AuthMethod{ssh.Password(*password)}
	default:
		fatal("need -p password or -i key")
	}

	client, err := ssh.Dial("tcp", *server, &ssh.ClientConfig{
		User:            *user,
		Auth:            auth,
		HostKeyCallback: hostKeyCallback(*known, *server),
		Timeout:         15 * time.Second,
	})
	if err != nil {
		fatal("ssh dial: " + err.Error())
	}
	defer client.Close()
	fmt.Println("ssh connected")

	ln, err := net.Listen("tcp", *listen)
	if err != nil {
		fatal("listen: " + err.Error())
	}
	fmt.Println("socks5 on", *listen)
	for {
		c, err := ln.Accept()
		if err != nil {
			continue
		}
		go serve(client, c)
	}
}

func fatal(msg string) {
	fmt.Fprintln(os.Stderr, msg)
	os.Exit(1)
}

// hostKeyCallback pins the server's key on first use (TOFU) when a known-file is given.
func hostKeyCallback(path, server string) ssh.HostKeyCallback {
	return func(hostname string, remote net.Addr, key ssh.PublicKey) error {
		if path == "" {
			return nil
		}
		b64 := base64.StdEncoding.EncodeToString(key.Marshal())
		needle := []byte(b64 + " " + server)
		if data, err := os.ReadFile(path); err == nil {
			if bytes.Contains(data, needle) {
				return nil
			}
			return fmt.Errorf("HOST KEY MISMATCH for %s (possible MITM)", server)
		}
		_ = os.WriteFile(path, append(needle, '\n'), 0o600)
		return nil
	}
}

// serve speaks SOCKS5 (no-auth, TCP CONNECT) and tunnels each request over ssh.
func serve(client *ssh.Client, c net.Conn) {
	defer c.Close()
	// Handshake deadline only; the tunnel itself may be idle for a long time.
	_ = c.SetDeadline(time.Now().Add(30 * time.Second))

	hdr := make([]byte, 258)
	if _, err := io.ReadFull(c, hdr[:2]); err != nil || hdr[0] != 5 {
		return
	}
	n := int(hdr[1])
	if _, err := io.ReadFull(c, hdr[:n]); err != nil {
		return
	}
	if _, err := c.Write([]byte{5, 0}); err != nil { // no-auth only
		return
	}
	if _, err := io.ReadFull(c, hdr[:4]); err != nil || hdr[0] != 5 {
		return
	}
	if hdr[1] != 1 { // CONNECT only — same as OpenSSH -D
		_, _ = c.Write([]byte{5, 7, 0, 1, 0, 0, 0, 0, 0, 0})
		return
	}
	var host string
	switch hdr[3] {
	case 1:
		if _, err := io.ReadFull(c, hdr[:4]); err != nil {
			return
		}
		host = net.IP(hdr[:4]).String()
	case 3:
		if _, err := io.ReadFull(c, hdr[:1]); err != nil {
			return
		}
		l := int(hdr[0])
		if _, err := io.ReadFull(c, hdr[:l]); err != nil {
			return
		}
		host = string(hdr[:l])
	case 4:
		if _, err := io.ReadFull(c, hdr[:16]); err != nil {
			return
		}
		host = net.IP(hdr[:16]).String()
	default:
		_, _ = c.Write([]byte{5, 8, 0, 1, 0, 0, 0, 0, 0, 0})
		return
	}
	if _, err := io.ReadFull(c, hdr[:2]); err != nil {
		return
	}
	port := int(hdr[0])<<8 | int(hdr[1])
	target := net.JoinHostPort(host, fmt.Sprintf("%d", port))

	_ = c.SetDeadline(time.Time{})
	rc, err := client.Dial("tcp", target)
	if err != nil {
		_, _ = c.Write([]byte{5, 5, 0, 1, 0, 0, 0, 0, 0, 0}) // connection refused
		return
	}
	if _, err := c.Write([]byte{5, 0, 0, 1, 0, 0, 0, 0, 0, 0}); err != nil {
		rc.Close()
		return
	}

	var wg sync.WaitGroup
	wg.Add(2)
	go func() {
		defer wg.Done()
		_, _ = io.Copy(rc, c)
		rc.Close()
		c.Close()
	}()
	go func() {
		defer wg.Done()
		_, _ = io.Copy(c, rc)
		rc.Close()
		c.Close()
	}()
	wg.Wait()
}

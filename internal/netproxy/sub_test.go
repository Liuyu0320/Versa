package netproxy

import (
	"strings"
	"testing"
)

func TestParseSubscriptionNodes(t *testing.T) {
	t.Parallel()
	yamlSub := `
proxies:
  - {name: "香港 HTTP", type: http, server: 1.2.3.4, port: 8080}
  - {name: "日本 SOCKS5", type: socks5, server: 5.6.7.8, port: 1080, username: u, password: p}
  - {name: "新加坡 Trojan", type: trojan, server: sg.example.com, port: 443}
proxy-groups:
  - name: Auto
`
	nodes := ParseSubscriptionNodes(yamlSub)
	if len(nodes) != 3 {
		t.Fatalf("parsed %d nodes, want 3: %+v", len(nodes), nodes)
	}
	if !nodes[0].Direct || nodes[0].ProxyURL != "http://1.2.3.4:8080" {
		t.Fatalf("node[0] = %+v", nodes[0])
	}
	if !nodes[1].Direct || nodes[1].ProxyURL != "socks5://u:p@5.6.7.8:1080" {
		t.Fatalf("node[1] = %+v", nodes[1])
	}
	if nodes[2].Direct || nodes[2].Type != "trojan" {
		t.Fatalf("node[2] = %+v", nodes[2])
	}
}

func TestBuildMihomoConfigYAML(t *testing.T) {
	t.Parallel()
	cfg := BuildMihomoConfigYAML(23456, 23457, "https://sub.example.com/clash?token=abc")
	for _, want := range []string{
		"mixed-port: 23456",
		"external-controller: 127.0.0.1:23457",
		"allow-lan: false",
		`"https://sub.example.com/clash?token=abc"`,
		"name: VERSA-SELECT",
		"name: VERSA-AUTO",
		"type: url-test",
		"MATCH,VERSA-SELECT",
	} {
		if !strings.Contains(cfg, want) {
			t.Errorf("config missing %q:\n%s", want, cfg)
		}
	}
}

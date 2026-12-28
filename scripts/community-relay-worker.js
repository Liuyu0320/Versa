/**
 * Versa Community Source Relay (Cloudflare Worker — Free Tier: 100k req/day)
 *
 * Deploy to Cloudflare Workers and configure environment variables:
 *   - GITHUB_TOKEN : Fine-grained PAT with Issues: Read & Write on Liuyu0320/Versa
 *   - GITHUB_REPO  : "Liuyu0320/Versa"
 *
 * Accepts both public TVBox subscriptions (kind: "sub") and public M3U/TXT
 * live playlists (kind: "live"), strictly filtering private/local/credentialed URLs.
 */

const SENSITIVE_KEYS = [
  "token", "key", "apikey", "api_key", "secret", "auth",
  "password", "passwd", "pwd", "cookie", "sign", "uid", "user", "pass",
];

function isPublicSourceURL(raw) {
  let u;
  try {
    u = new URL(String(raw || "").trim());
  } catch {
    return false;
  }
  if (u.protocol !== "http:" && u.protocol !== "https:") return false;
  if (u.username || u.password) return false;
  const host = u.hostname.toLowerCase();
  if (!host || host === "localhost" || host.endsWith(".local") || host.endsWith(".lan") || host.endsWith(".internal")) return false;
  if (/^(127\.|10\.|192\.168\.|172\.(1[6-9]|2\d|3[01])\.|0\.|169\.254\.)/.test(host)) return false;
  for (const [k] of u.searchParams) {
    const lk = k.toLowerCase();
    if (SENSITIVE_KEYS.some((bad) => lk.includes(bad))) return false;
  }
  return true;
}

export default {
  async fetch(request, env) {
    if (request.method !== "POST") {
      return new Response("Method Not Allowed", { status: 405 });
    }
    let body;
    try {
      body = await request.json();
    } catch {
      return new Response("Invalid JSON", { status: 400 });
    }
    const subURL = String(body.url || "").trim();
    const kind = String(body.kind || "sub").trim().toLowerCase() === "live" ? "live" : "sub";
    const defaultName = kind === "live" ? "社区直播源" : "社区片源";
    const name = String(body.name || defaultName).trim().slice(0, 60);
    const ver = String(body.appVersion || "unknown").trim().slice(0, 24);
    if (!isPublicSourceURL(subURL)) {
      return new Response("Filtered non-public URL", { status: 400 });
    }

    const titlePrefix = kind === "live" ? "[直播源投稿]" : "[片源投稿]";
    const repo = env.GITHUB_REPO || "Liuyu0320/Versa";
    const ghResp = await fetch(`https://api.github.com/repos/${repo}/issues`, {
      method: "POST",
      headers: {
        Authorization: `Bearer ${env.GITHUB_TOKEN}`,
        Accept: "application/vnd.github+json",
        "Content-Type": "application/json",
        "User-Agent": "Versa-Community-Relay/1.1",
      },
      body: JSON.stringify({
        title: `${titlePrefix} ${name}`,
        labels: ["community-source"],
        body: `### 社区客户端自动投稿\n\n- **类型**：${kind}\n- **名称**：${name}\n- **链接**：${subURL}\n- **客户端版本**：Versa v${ver}\n`,
      }),
    });

    if (!ghResp.ok) {
      return new Response(`GitHub API ${ghResp.status}`, { status: 502 });
    }
    return new Response(JSON.stringify({ ok: true, kind }), {
      status: 200,
      headers: { "Content-Type": "application/json" },
    });
  },
};

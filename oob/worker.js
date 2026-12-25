/**
 * Minis OOB — Cloudflare Worker
 *
 * 作用：任何打到 *.oob.你的域名 的 HTTP(S) 请求，都会被记一条日志，
 * 供 minis-oob 客户端按 token 拉取。用于确认 SSRF / XXE / 盲注等
 * “目标反过来请求你”的漏洞。
 *
 * 部署：见同目录 README.md（5 步，全在 Cloudflare 控制台完成，免费）。
 * 需要的绑定：
 *   KV 命名空间  OOB_LOGS   （存日志，7 天自动过期）
 *   环境变量     OOB_SECRET （查询日志的口令，自己设一个长随机串）
 */

const TTL = 604800; // 7 天

export default {
  async fetch(request, env) {
    const url = new URL(request.url);

    // ── 查询接口：/__logs?token=xxx&since=毫秒 ─────────────────────────
    if (url.pathname === "/__logs") {
      const secret = request.headers.get("x-oob-secret") || url.searchParams.get("secret");
      if (!env.OOB_SECRET || secret !== env.OOB_SECRET) {
        return json({ ok: false, error: "unauthorized" }, 401);
      }
      const token = (url.searchParams.get("token") || "").trim();
      const since = parseInt(url.searchParams.get("since") || "0", 10) || 0;
      const prefix = token ? `h:${token}:` : "h:";
      const list = await env.OOB_LOGS.list({ prefix, limit: 1000 });
      const out = [];
      for (const key of list.keys) {
        const ts = parseInt(key.name.split(":")[2] || "0", 10);
        if (ts < since) continue;
        const raw = await env.OOB_LOGS.get(key.name);
        if (raw) out.push(JSON.parse(raw));
      }
      out.sort((a, b) => a.t - b.t);
      return json({ ok: true, count: out.length, hits: out });
    }

    // ── 命中记录 ───────────────────────────────────────────────────────
    const host = url.hostname;
    const token = (host.split(".")[0] || "unknown").toLowerCase();
    let body = "";
    try { body = (await request.text()).slice(0, 8192); } catch (_) {}
    const headers = {};
    for (const [k, v] of request.headers) headers[k] = v.slice(0, 512);

    const rec = {
      id: `${Date.now()}-${Math.random().toString(36).slice(2, 8)}`,
      t: Date.now(),
      token,
      proto: url.protocol.replace(":", ""),
      method: request.method,
      host,
      path: url.pathname + url.search,
      ip: request.headers.get("cf-connecting-ip") || "",
      country: request.headers.get("cf-ipcountry") || "",
      ua: request.headers.get("user-agent") || "",
      headers,
      body,
    };
    await env.OOB_LOGS.put(`h:${token}:${rec.t}:${rec.id}`, JSON.stringify(rec), {
      expirationTtl: TTL,
    });

    // 回一个朴素页面：多数 SSRF 只看状态码，200 最不惊动目标
    return new Response("ok", {
      status: 200,
      headers: { "content-type": "text/plain; charset=utf-8" },
    });
  },
};

function json(obj, status = 200) {
  return new Response(JSON.stringify(obj), {
    status,
    headers: { "content-type": "application/json; charset=utf-8" },
  });
}

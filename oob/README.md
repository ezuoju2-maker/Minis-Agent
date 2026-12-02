# Minis OOB · 零成本带外通道（Cloudflare Worker）

用来确认「目标反过来请求你」的漏洞：SSRF、XXE、盲注、无回显命令执行。
全部在 Cloudflare 免费计划内完成，不需要服务器、不需要信用卡。

## 一、准备

1. 一个托管在 Cloudflare 的域名（dnshe 免费子域把 NS 指到 CF 也行）。
2. 打开 Cloudflare 控制台 → **Workers & Pages** → Create → Worker，名字随意（例如 `minis-oob`）。

## 二、建一个 KV

**Storage & Databases → KV → Create namespace**，名字 `OOB_LOGS`。

回到 Worker → **Settings → Bindings → Add → KV namespace**：

- Variable name：`OOB_LOGS`
- KV namespace：选刚才建的

再加一个环境变量（**Settings → Variables**）：

- `OOB_SECRET` = 一串你自己生成的长随机口令（比如 32 位）

## 三、贴代码

把 `worker.js` 全文粘进 Worker 编辑器，Deploy。
记下地址，形如 `https://minis-oob.你的账号.workers.dev`。

## 四、接域名（关键）

Worker → **Settings → Domains & Routes → Add → Custom domain**，填：

```
*.oob.你的域名
```

Cloudflare 会自动建一条通配 DNS 记录并签证书（一分钟左右）。
之后任意 `xxx.oob.你的域名` 都会打到这个 Worker。

> 没有自定义域名也能用 `workers.dev`，但通配子域不支持，只能靠路径传 token。
> 用域名才能真正做到 `<token>.oob.你的域名`，也才像正常域名。

## 五、在 Minis 里配好

```bash
minis-oob init https://minis-oob.你的账号.workers.dev 你设置的OOB_SECRET
minis-oob new 登录接口盲注
```

它会打印这次测试专用的 hostname，例如：

```
https://k3f9x2m1q8za.oob.你的域名/x
```

把它放进 SSRF 参数、XXE 外部实体、盲注的 DNS 查询里，然后：

```bash
minis-oob wait k3f9x2m1q8za 180
```

命中会打印方法、路径、来源 IP、国家、UA、请求体。日志在 Worker 的 KV 里保留 7 天。

## 限制（先说清楚）

- **只有 HTTP/HTTPS**。Cloudflare 免费版拿不到 DNS 逐条日志，所以 DNS 类盲注这一版覆盖不了。
- 想补 DNS，需要一台有公网 IP 的机器跑权威 DNS（Oracle 永久免费层即可），把
  `*.oob.你的域名` 的 NS 指过去，再跑 interactsh 或自建 DNS 记录器。接口已经留好，
  后续 `minis-oob` 加一个 `dns` 子命令就能接。
- 免费版条款不允许把它当通用代理/VPN，这个 Worker 只做「记录回调」，不转发流量。

## 为什么不用公共 OOB

dnslog.cn、webhook.site、公共 interactsh 都是共享的：别人能看到你的 payload 和命中，
域名早被 WAF 与安全设备拉黑，随时可能下线。真实项目不能用。

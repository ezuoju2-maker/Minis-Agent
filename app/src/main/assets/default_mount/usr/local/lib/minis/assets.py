#!/usr/bin/env python3
"""minis-assets — 黑盒攻击资产/发现库（SQLite，单文件）。仅用于已授权项目。

为什么要有它：黑盒项目里真正拖垮上下文的是“我测过哪些、哪些还活着、哪条结论有证据”，
不是单个请求。库落在 /var/minis/assets/assets.db，按项目分区，跨会话可查。

  minis-assets project new <名字> [--scope 授权范围]   建项目并切过去
  minis-assets project use <名字> | project ls
  minis-assets add <值> [-k domain|ip|url|service|host|other] [--source 来源] [--note 备注]
  minis-assets ls [-k 类型] [--status alive|dead|unknown] [-q 关键字] [--limit 50]
  minis-assets show <id|值>                资产详情 + 关联发现
  minis-assets status <id|值> <alive|dead|unknown>
  minis-assets note <id|值> <文本>
  minis-assets finding --title 标题 --sev critical|high|medium|low|info \
                        --conf confirmed|likely|suspected [--asset id|值] [--evidence 证据]
  minis-assets findings [--sev high]
  minis-assets stage <阶段名> [--status running|done|blocked] [--note 说明]
  minis-assets stages
  minis-assets stats
  minis-assets export md|json|csv [输出路径]
  minis-assets sql "SELECT ..."            只读查询
  minis-assets import <文件>               每行一个值，可写 值,类型
  minis-assets push <url> [--token T]      整库推到远程（PUT JSON），多机/多人共用一份
  minis-assets pull <url> [--token T]
  minis-assets serve [--port 8787] [--token T]   开同步点，同网设备 pull 本机 /dump      从远程合并回来（按 项目+类型+值 去重）

环境变量 MINIS_ASSETS_DIR 可改库目录（默认 /var/minis/assets）。
"""
import csv
import io
import json
import os
import re
import sqlite3
import sys
import time

DIR = os.environ.get("MINIS_ASSETS_DIR", "/var/minis/assets")
DB = os.path.join(DIR, "assets.db")
CUR = os.path.join(DIR, "current.json")

SCHEMA = """
CREATE TABLE IF NOT EXISTS projects(
  id INTEGER PRIMARY KEY, name TEXT UNIQUE, scope TEXT DEFAULT '', created REAL);
CREATE TABLE IF NOT EXISTS assets(
  id INTEGER PRIMARY KEY, project TEXT, kind TEXT, value TEXT, source TEXT DEFAULT '',
  status TEXT DEFAULT 'unknown', note TEXT DEFAULT '', created REAL, updated REAL,
  UNIQUE(project, kind, value));
CREATE TABLE IF NOT EXISTS findings(
  id INTEGER PRIMARY KEY, project TEXT, asset TEXT, title TEXT, sev TEXT, conf TEXT,
  evidence TEXT DEFAULT '', created REAL);
CREATE TABLE IF NOT EXISTS stages(
  id INTEGER PRIMARY KEY, project TEXT, name TEXT, status TEXT, note TEXT DEFAULT '',
  ts REAL);
"""

SEV_ORDER = {"critical": 0, "high": 1, "medium": 2, "low": 3, "info": 4}


def die(msg):
    print("x " + msg, file=sys.stderr)
    sys.exit(1)


def conn():
    os.makedirs(DIR, exist_ok=True)
    c = sqlite3.connect(DB, timeout=10)
    c.row_factory = sqlite3.Row
    c.executescript(SCHEMA)
    return c


def cur_project(c):
    try:
        with open(CUR, encoding="utf-8") as f:
            name = json.load(f).get("name")
    except Exception:
        name = None
    if not name:
        row = c.execute("SELECT name FROM projects ORDER BY id LIMIT 1").fetchone()
        name = row["name"] if row else "default"
        if not row:
            c.execute("INSERT OR IGNORE INTO projects(name, scope, created) VALUES(?,?,?)",
                      (name, "", time.time()))
            c.commit()
        use_project(name, quiet=True)
    return name


def use_project(name, quiet=False):
    os.makedirs(DIR, exist_ok=True)
    with open(CUR, "w", encoding="utf-8") as f:
        json.dump({"name": name}, f, ensure_ascii=False)
    if not quiet:
        print("当前项目: " + name)


def opt(args, name, default=""):
    if name in args:
        i = args.index(name)
        if i + 1 < len(args):
            return args[i + 1]
    return default


def positional(args, skip=0):
    res = []
    skip_next = False
    for i, a in enumerate(args):
        if skip_next:
            skip_next = False
            continue
        if a.startswith("-"):
            if a in ("-k", "--kind", "--source", "--note", "--status", "--scope", "--limit",
                     "--title", "--sev", "--conf", "--asset", "--evidence", "--response", "--request",
                     "--lines"):
                skip_next = True
            continue
        res.append(a)
    return res[skip:]


def guess_kind(v):
    if v.startswith("http://") or v.startswith("https://"):
        return "url"
    try:
        parts = v.split(".")
        if len(parts) == 4 and all(0 <= int(p) <= 255 for p in parts):
            return "ip"
    except Exception:
        pass
    if ":" in v and v.split(":")[-1].isdigit():
        return "service"
    return "domain"


def find_asset(c, project, key):
    key = str(key).strip()
    if key.isdigit():
        row = c.execute("SELECT * FROM assets WHERE project=? AND id=?", (project, int(key))).fetchone()
        if row:
            return row
    return c.execute("SELECT * FROM assets WHERE project=? AND value=?", (project, key)).fetchone()


def cmd_project(c, args):
    sub = positional(args)
    if not sub:
        return die("用法: minis-assets project new|use|ls")
    action = sub[0]
    if action == "ls" or action == "list":
        rows = c.execute("SELECT p.name, p.scope, COUNT(a.id) n FROM projects p "
                         "LEFT JOIN assets a ON a.project=p.name GROUP BY p.name ORDER BY p.id").fetchall()
        for r in rows:
            print("%-24s %-4d %s" % (r["name"], r["n"], r["scope"] or ""))
        return
    if len(sub) < 2:
        return die("用法: minis-assets project %s <名字>" % action)
    name = sub[1]
    if action == "new":
        scope = opt(args, "--scope")
        c.execute("INSERT OR IGNORE INTO projects(name, scope, created) VALUES(?,?,?)",
                  (name, scope, time.time()))
        c.execute("UPDATE projects SET scope=? WHERE name=? AND ?<>''", (scope, name, scope))
        c.commit()
        use_project(name)
    elif action == "use":
        row = c.execute("SELECT name FROM projects WHERE name=?", (name,)).fetchone()
        if not row:
            c.execute("INSERT OR IGNORE INTO projects(name, created) VALUES(?,?)", (name, time.time()))
            c.commit()
        use_project(name)
    else:
        die("未知 project 子命令: " + action)


def cmd_add(c, args):
    project = cur_project(c)
    vals = positional(args)
    if not vals:
        return die("用法: minis-assets add <值> [-k 类型] [--source 来源] [--note 备注]")
    added = 0
    for v in vals:
        v = v.strip()
        if not v:
            continue
        kind = opt(args, "-k") or opt(args, "--kind") or guess_kind(v)
        src = opt(args, "--source")
        note = opt(args, "--note")
        now = time.time()
        try:
            c.execute("INSERT INTO assets(project, kind, value, source, note, created, updated) "
                      "VALUES(?,?,?,?,?,?,?)", (project, kind, v, src, note, now, now))
            added += 1
        except sqlite3.IntegrityError:
            c.execute("UPDATE assets SET updated=?, source=CASE WHEN ?<>'' THEN ? ELSE source END, "
                      "note=CASE WHEN ?<>'' THEN ? ELSE note END WHERE project=? AND kind=? AND value=?",
                      (now, src, src, note, note, project, kind, v))
    c.commit()
    print("入库 %d 条（项目 %s）" % (added, project))


def cmd_ls(c, args):
    project = cur_project(c)
    sql = "SELECT * FROM assets WHERE project=?"
    params = [project]
    kind = opt(args, "-k") or opt(args, "--kind")
    status = opt(args, "--status")
    q = opt(args, "-q")
    limit = int(opt(args, "--limit", "80"))
    if kind:
        sql += " AND kind=?"
        params.append(kind)
    if status:
        sql += " AND status=?"
        params.append(status)
    if q:
        sql += " AND (value LIKE ? OR note LIKE ? OR source LIKE ?)"
        params += ["%" + q + "%"] * 3
    sql += " ORDER BY id DESC LIMIT ?"
    params.append(limit)
    rows = c.execute(sql, params).fetchall()
    if not rows:
        print("没有资产（minis-assets add <值> 入库）")
        return
    for r in rows:
        print("%-4d %-8s %-45s %-8s %s" % (r["id"], r["kind"], r["value"][:45], r["status"],
                                           (r["note"] or r["source"] or "")[:40]))


def cmd_show(c, args):
    project = cur_project(c)
    keys = positional(args)
    if not keys:
        return die("用法: minis-assets show <id|值>")
    row = find_asset(c, project, keys[0])
    if not row:
        return die("没找到: " + keys[0])
    print("#%d %s  %s  status=%s" % (row["id"], row["kind"], row["value"], row["status"]))
    if row["source"]:
        print("来源: " + row["source"])
    if row["note"]:
        print("备注: " + row["note"])
    fs = c.execute("SELECT * FROM findings WHERE project=? AND asset=? ORDER BY id",
                   (project, row["value"])).fetchall()
    if fs:
        print("发现 %d 条:" % len(fs))
        for f in fs:
            print("  [%s/%s] %s" % (f["sev"], f["conf"], f["title"]))
            if f["evidence"]:
                print("      " + f["evidence"][:300].replace("\n", " "))


def cmd_status(c, args):
    project = cur_project(c)
    vals = positional(args)
    if len(vals) < 2:
        return die("用法: minis-assets status <id|值> <alive|dead|unknown>")
    row = find_asset(c, project, vals[0])
    if not row:
        return die("没找到: " + vals[0])
    c.execute("UPDATE assets SET status=?, updated=? WHERE id=?", (vals[1], time.time(), row["id"]))
    c.commit()
    print("%s -> %s" % (row["value"], vals[1]))


def cmd_note(c, args):
    project = cur_project(c)
    vals = positional(args)
    if len(vals) < 2:
        return die("用法: minis-assets note <id|值> <文本>")
    row = find_asset(c, project, vals[0])
    if not row:
        return die("没找到: " + vals[0])
    text = " ".join(vals[1:])
    c.execute("UPDATE assets SET note=?, updated=? WHERE id=?", (text, time.time(), row["id"]))
    c.commit()
    print("已记笔记")


def cmd_finding(c, args):
    project = cur_project(c)
    title = opt(args, "--title")
    if not title:
        vals = positional(args)
        title = vals[0] if vals else ""
    if not title:
        return die("用法: minis-assets finding --title 标题 --sev high --conf confirmed [--asset 值] [--evidence 证据]")
    sev = (opt(args, "--sev", "info") or "info").lower()
    conf = (opt(args, "--conf", "suspected") or "suspected").lower()
    if sev not in SEV_ORDER:
        die("--sev 只能是 critical/high/medium/low/info")
    if conf not in ("confirmed", "likely", "suspected"):
        die("--conf 只能是 confirmed/likely/suspected")
    asset = opt(args, "--asset")
    ev = opt(args, "--evidence") or ((opt(args, "--request", "")) + " " + (opt(args, "--response", ""))).strip()
    c.execute("INSERT INTO findings(project, asset, title, sev, conf, evidence, created) VALUES(?,?,?,?,?,?,?)",
              (project, asset, title, sev, conf, ev, time.time()))
    c.commit()
    print("已记录 [%s/%s] %s" % (sev, conf, title))


def cmd_findings(c, args):
    project = cur_project(c)
    sev = opt(args, "--sev")
    sql = "SELECT * FROM findings WHERE project=?"
    params = [project]
    if sev:
        sql += " AND sev=?"
        params.append(sev)
    rows = c.execute(sql, params).fetchall()
    rows.sort(key=lambda r: SEV_ORDER.get(r["sev"], 9))
    if not rows:
        print("还没有发现")
        return
    for r in rows:
        print("%-8s %-10s %-50s %s" % (r["sev"], r["conf"], r["title"][:50], r["asset"] or ""))


def cmd_stage(c, args):
    project = cur_project(c)
    vals = positional(args)
    if not vals:
        rows = c.execute("SELECT * FROM stages WHERE project=? ORDER BY id DESC LIMIT 40", (project,)).fetchall()
        if not rows:
            print("还没有阶段记录")
        for r in rows:
            print("%-4d %-28s %-8s %s" % (r["id"], r["name"], r["status"],
                                          time.strftime("%m-%d %H:%M", time.localtime(r["ts"]))))
        return
    c.execute("INSERT INTO stages(project, name, status, note, ts) VALUES(?,?,?,?,?)",
              (project, vals[0], opt(args, "--status", "running"), opt(args, "--note"), time.time()))
    c.commit()
    print("阶段已记录: %s (%s)" % (vals[0], opt(args, "--status", "running")))


def cmd_stats(c, args):
    project = cur_project(c)
    a = c.execute("SELECT kind, COUNT(*) n FROM assets WHERE project=? GROUP BY kind", (project,)).fetchall()
    s = c.execute("SELECT status, COUNT(*) n FROM assets WHERE project=? GROUP BY status", (project,)).fetchall()
    f = c.execute("SELECT sev, COUNT(*) n FROM findings WHERE project=? GROUP BY sev", (project,)).fetchall()
    print("项目: " + project)
    print("资产 %d：" % sum(r["n"] for r in a) + ", ".join("%s=%d" % (r["kind"], r["n"]) for r in a))
    print("状态：" + ", ".join("%s=%d" % (r["status"], r["n"]) for r in s))
    if f:
        print("发现：" + ", ".join("%s=%d" % (r["sev"], r["n"]) for r in f))


def cmd_export(c, args):
    project = cur_project(c)
    vals = positional(args)
    fmt = vals[0] if vals else "md"
    path = vals[1] if len(vals) > 1 else ""
    assets = c.execute("SELECT * FROM assets WHERE project=? ORDER BY kind, value", (project,)).fetchall()
    finds = c.execute("SELECT * FROM findings WHERE project=?", (project,)).fetchall()
    finds.sort(key=lambda r: SEV_ORDER.get(r["sev"], 9))
    stages = c.execute("SELECT * FROM stages WHERE project=? ORDER BY id", (project,)).fetchall()
    if fmt == "json":
        data = json.dumps({"project": project,
                           "assets": [dict(r) for r in assets],
                           "findings": [dict(r) for r in finds],
                           "stages": [dict(r) for r in stages]}, ensure_ascii=False, indent=1)
    elif fmt == "html":
        rows = []
        for r in assets:
            rows.append("<tr><td>%d</td><td>%s</td><td><code>%s</code></td><td>%s</td><td>%s</td></tr>" % (
                r["id"], r["kind"], r["value"], r["status"], (r["note"] or "").replace("<", "&lt;")))
        # 每条发现给一条可直接复现的 curl
        for idx, r in enumerate(finds):
            ev = (r["evidence"] or "")
            m = re.search(r"(https?://[^\s,;\"']+)", ev)
            if m:
                r = dict(r)
                finds[idx] = r
                r["evidence"] = ev + "\n\n# 复现\ncurl -sS -k -i '%s'" % m.group(1)
        cards = []
        for r in finds:
            cards.append(
                "<div class='card %s'><h3>[%s] %s</h3><p>置信度：<b>%s</b>　资产：<code>%s</code></p>"
                "<pre>%s</pre></div>" % (
                    r["sev"], r["sev"].upper(), r["title"].replace("<", "&lt;"), r["conf"],
                    (r["asset"] or "-").replace("<", "&lt;"),
                    (r["evidence"] or "").replace("<", "&lt;")[:2000]))
        stage_html = "".join("<li>%s — %s</li>" % (x["name"], x["status"]) for x in stages)
        sev_count = {}
        for r in finds:
            sev_count[r["sev"]] = sev_count.get(r["sev"], 0) + 1
        summary = "".join(
            "<div class='stat %s'><b>%d</b><span>%s</span></div>" % (k, sev_count.get(k, 0), k.upper())
            for k in ("critical", "high", "medium", "low", "info"))
        data = """<!doctype html><html lang="zh"><meta charset="utf-8">
<title>%s 测试报告</title>
<style>
body{font-family:-apple-system,"PingFang SC",sans-serif;max-width:960px;margin:32px auto;padding:0 16px;color:#1c1c1e}
h1{font-size:26px}h2{font-size:19px;margin-top:32px;border-bottom:1px solid #eee;padding-bottom:6px}
table{width:100%%;border-collapse:collapse;font-size:13px}
th,td{border-bottom:1px solid #eee;padding:6px 8px;text-align:left;vertical-align:top}
code{background:#f5f5f7;padding:1px 4px;border-radius:4px;font-size:12px}
.card{border:1px solid #eee;border-left:4px solid #999;border-radius:8px;padding:10px 14px;margin:10px 0}
.card.critical{border-left-color:#d70015}.card.high{border-left-color:#ff9500}
.card.medium{border-left-color:#ffcc00}.card.low{border-left-color:#34c759}
pre{white-space:pre-wrap;word-break:break-all;font-size:12px;background:#fafafa;padding:8px;border-radius:6px}
.meta{color:#8e8e93;font-size:12px}
.stats{display:flex;gap:10px;margin:14px 0}
.stat{flex:1;border:1px solid #eee;border-radius:10px;padding:10px;text-align:center}
.stat b{display:block;font-size:22px}
.stat span{font-size:11px;color:#8e8e93}
.stat.critical{border-color:#d70015}.stat.high{border-color:#ff9500}
.stat.medium{border-color:#ffcc00}
</style>
<h1>%s 测试报告</h1>
<p class="meta">资产 %d 条　发现 %d 条　生成于 %s</p>
<div class="stats">%s</div>
<h2>资产</h2>
<table><tr><th>#</th><th>类型</th><th>值</th><th>状态</th><th>备注</th></tr>%s</table>
<h2>发现</h2>%s
<h2>阶段</h2><ul>%s</ul>
</html>""" % (project, project, len(assets), len(finds),
              time.strftime("%Y-%m-%d %H:%M"), summary, "".join(rows), "".join(cards) or "<p>暂无</p>",
              stage_html or "<li>暂无</li>")
    elif fmt == "csv":
        buf = io.StringIO()
        w = csv.writer(buf)
        w.writerow(["id", "kind", "value", "status", "source", "note"])
        for r in assets:
            w.writerow([r["id"], r["kind"], r["value"], r["status"], r["source"], r["note"]])
        w.writerow([])
        w.writerow(["id", "asset", "title", "sev", "conf", "evidence"])
        for r in finds:
            w.writerow([r["id"], r["asset"], r["title"], r["sev"], r["conf"], r["evidence"]])
        data = buf.getvalue()
    else:
        lines = ["# %s 测试记录" % project, "",
                 "## 资产（%d）" % len(assets), "", "| # | 类型 | 值 | 状态 | 备注 |", "|---|---|---|---|---|"]
        for r in assets:
            lines.append("| %d | %s | `%s` | %s | %s |" % (r["id"], r["kind"], r["value"], r["status"],
                                                           (r["note"] or "").replace("|", "/")))
        lines += ["", "## 发现（%d）" % len(finds), ""]
        for r in finds:
            lines.append("### [%s] %s" % (r["sev"].upper(), r["title"]))
            lines.append("")
            lines.append("- 置信度: %s" % r["conf"])
            if r["asset"]:
                lines.append("- 资产: `%s`" % r["asset"])
            if r["evidence"]:
                lines.append("- 证据: %s" % r["evidence"][:500])
            lines.append("")
        if stages:
            lines += ["## 阶段", ""]
            for r in stages:
                lines.append("- %s — %s" % (r["name"], r["status"]))
        data = "\n".join(lines) + "\n"
    if path:
        with open(path, "w", encoding="utf-8") as f:
            f.write(data)
        print("已导出: " + path)
    else:
        print(data)


def cmd_sql(c, args):
    vals = positional(args)
    if not vals:
        return die("用法: minis-assets sql \"SELECT ...\"")
    q = " ".join(vals)
    if not q.strip().lower().startswith("select"):
        return die("只允许 SELECT")
    rows = c.execute(q).fetchall()
    for r in rows:
        print(" | ".join("" if v is None else str(v) for v in tuple(r)))


def cmd_import(c, args):
    project = cur_project(c)
    vals = positional(args)
    if not vals:
        return die("用法: minis-assets import <文件>")
    n = 0
    with open(vals[0], encoding="utf-8", errors="replace") as f:
        for line in f:
            line = line.strip()
            if not line or line.startswith("#"):
                continue
            parts = [p.strip() for p in line.split(",")]
            v = parts[0]
            kind = parts[1] if len(parts) > 1 and parts[1] else guess_kind(v)
            try:
                c.execute("INSERT INTO assets(project, kind, value, source, created, updated) "
                          "VALUES(?,?,?,?,?,?)", (project, kind, v, vals[0], time.time(), time.time()))
                n += 1
            except sqlite3.IntegrityError:
                pass
    c.commit()
    print("导入 %d 条" % n)


def _dump(c):
    def rows(q):
        return [dict(r) for r in c.execute(q).fetchall()]
    return {"v": 1, "ts": time.time(),
            "projects": rows("SELECT name, scope, created FROM projects"),
            "assets": rows("SELECT project, kind, value, source, status, note, created, updated FROM assets"),
            "findings": rows("SELECT project, asset, title, sev, conf, evidence, created FROM findings"),
            "stages": rows("SELECT project, name, status, note, ts FROM stages")}


def _headers(args):
    h = {"Content-Type": "application/json", "User-Agent": "minis-assets/1"}
    tok = opt(args, "--token")
    if tok:
        h["Authorization"] = "Bearer " + tok
    return h


def cmd_push(c, args):
    import urllib.request
    vals = positional(args)
    if not vals:
        return die("用法: minis-assets push <url> [--token T]（PUT 整库 JSON 到这个地址）")
    url = vals[0]
    body = json.dumps(_dump(c), ensure_ascii=False).encode()
    req = urllib.request.Request(url, data=body, headers=_headers(args), method="PUT")
    try:
        r = urllib.request.urlopen(req, timeout=30)
        print("已推送 %d 字节 → %s (%s)" % (len(body), url, r.status))
    except Exception as e:
        die("推送失败: %s" % e)


def _merge(c, d):
    n = {"project": 0, "asset": 0, "finding": 0, "stage": 0}
    for p in d.get("projects") or []:
        try:
            c.execute("INSERT OR IGNORE INTO projects(name, scope, created) VALUES(?,?,?)",
                      (p.get("name"), p.get("scope") or "", p.get("created") or time.time()))
            n["project"] += 1
        except Exception:
            pass
    for a in d.get("assets") or []:
        try:
            c.execute("INSERT OR IGNORE INTO assets(project, kind, value, source, status, note, created, updated) "
                      "VALUES(?,?,?,?,?,?,?,?)",
                      (a.get("project"), a.get("kind"), a.get("value"), a.get("source") or "",
                       a.get("status") or "unknown", a.get("note") or "",
                       a.get("created") or time.time(), a.get("updated") or time.time()))
            n["asset"] += 1
        except Exception:
            pass
    for f in d.get("findings") or []:
        dup = c.execute("SELECT 1 FROM findings WHERE project=? AND title=? AND created=?",
                        (f.get("project"), f.get("title"), f.get("created"))).fetchone()
        if dup:
            continue
        c.execute("INSERT INTO findings(project, asset, title, sev, conf, evidence, created) VALUES(?,?,?,?,?,?,?)",
                  (f.get("project"), f.get("asset"), f.get("title"), f.get("sev"), f.get("conf"),
                   f.get("evidence") or "", f.get("created") or time.time()))
        n["finding"] += 1
    for s in d.get("stages") or []:
        c.execute("INSERT INTO stages(project, name, status, note, ts) VALUES(?,?,?,?,?)",
                  (s.get("project"), s.get("name"), s.get("status"), s.get("note") or "", s.get("ts") or time.time()))
        n["stage"] += 1
    c.commit()
    c.commit()
    return n


def cmd_pull(c, args):
    import urllib.request
    vals = positional(args)
    if not vals:
        return die("用法: minis-assets pull <url> [--token T]")
    url = vals[0]
    req = urllib.request.Request(url, headers=_headers(args), method="GET")
    try:
        d = json.loads(urllib.request.urlopen(req, timeout=30).read().decode("utf-8", "replace"))
    except Exception as e:
        return die("拉取失败: %s" % e)
    n = _merge(c, d)
    print("已合并：项目 %(project)d / 资产 %(asset)d / 发现 %(finding)d / 阶段 %(stage)d" % n)







def _dump(c):
    rows = lambda q: [dict(r) for r in c.execute(q).fetchall()]
    return {"projects": rows("SELECT name, scope, created FROM projects"),
            "assets": rows("SELECT project, kind, value, source, status, note, created, updated FROM assets"),
            "findings": rows("SELECT project, asset, title, sev, conf, evidence, created FROM findings"),
            "stages": rows("SELECT project, name, status, note, ts FROM stages")}


def cmd_serve(c, args):
    """在手机上开一个同步点：同一 Wi-Fi 下另一台设备 assets pull http://<ip>:8787/dump 即可合并。"""
    import socket
    import urllib.parse
    from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
    port = int(opt(args, "--port", "8787"))
    token = opt(args, "--token", "")

    class H(BaseHTTPRequestHandler):
        def _ok(self, obj):
            body = obj if isinstance(obj, bytes) else json.dumps(obj, ensure_ascii=False).encode()
            self.send_response(200)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

        def _auth(self):
            if not token:
                return True
            got = self.headers.get("X-Minis-Token")
            if got and got == token:
                return True
            q = urllib.parse.urlsplit(self.path).query
            if "token=" in q and urllib.parse.parse_qs(q).get("token", [""])[0] == token:
                return True
            self.send_response(403)
            self.end_headers()
            self.wfile.write(b'{"error":"bad token"}')
            return False

        def do_GET(self):
            if not self._auth():
                return
            if self.path.startswith("/dump"):
                cc = conn()
                try:
                    return self._ok(_dump(cc))
                finally:
                    cc.close()
            html = ("<h3>Minis 资产同步点</h3><p>在另一台设备执行：</p>"
                    "<pre>minis-assets pull http://%s:%d/dump%s</pre>"
                    "<p>或 POST 本机数据到 <code>/merge</code> 合并。</p>")
            body = (html % (self.server.addr, port, ("?token=" + token) if token else "")).encode()
            self.send_response(200)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

        def do_POST(self):
            if not self._auth() or not self.path.startswith("/merge"):
                return
            try:
                n = int(self.headers.get("Content-Length") or 0)
                d = json.loads(self.rfile.read(n).decode("utf-8", "replace"))
                cc = conn()
                try:
                    r = _merge(cc, d)
                finally:
                    cc.close()
            except Exception as e:
                return self._ok({"error": str(e)})
            self._ok({"merged": r})

        def log_message(self, *a):
            pass

    ip = "127.0.0.1"
    try:
        sk = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        sk.connect(("8.8.8.8", 80))
        ip = sk.getsockname()[0]
        sk.close()
    except Exception:
        pass
    srv = ThreadingHTTPServer(("0.0.0.0", port), H)
    srv.addr = ip
    print("同步点已开：http://%s:%d/dump%s" % (ip, port, ("?token=" + token) if token else ""))
    print("另一台设备：minis-assets pull http://%s:%d/dump%s" % (ip, port, ("?token=" + token) if token else ""))
    print("Ctrl-C 结束（前台运行）")
    try:
        srv.serve_forever()
    except KeyboardInterrupt:
        print("已关闭")


def main():
    args = sys.argv[1:]
    if not args or args[0] in ("help", "-h", "--help"):
        print(__doc__)
        return
    c = conn()
    cmd = args[0]
    table = {
        "project": cmd_project, "add": cmd_add, "ls": cmd_ls, "list": cmd_ls, "show": cmd_show,
        "status": cmd_status, "note": cmd_note, "finding": cmd_finding, "findings": cmd_findings,
        "stage": cmd_stage, "stages": cmd_stage, "stats": cmd_stats, "export": cmd_export,
        "sql": cmd_sql, "import": cmd_import,
        "push": cmd_push, "pull": cmd_pull, "serve": cmd_serve,
    }
    fn = table.get(cmd)
    if not fn:
        die("未知子命令: %s（minis-assets help 看列表）" % cmd)
    fn(c, args[1:])


if __name__ == "__main__":
    main()

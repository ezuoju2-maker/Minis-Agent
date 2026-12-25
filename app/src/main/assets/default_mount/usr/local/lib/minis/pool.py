#!/usr/bin/env python3
"""本机多进程任务队列：把扫描/爆破拆成任务，N 个进程抢着跑，杀了也不丢进度。

单手机也能吃满 CPU 与网络并发；等以后有多台设备，`serve` 开一个领取口，
另一台用 `worker --remote` 直接接进来——协议现在就位，不用改代码。

  minis-pool add <名字> -- <命令...>     任务入队（命令按参数数组存，不经过 shell）
  minis-pool run [-w 4] [--lease 300] [--drain]   起 4 个 worker 并行跑（--drain 队列空即退）
  minis-pool status | list [-s failed]   看进度 / 看某个状态的任务
  minis-pool retry [id|all]              失败或租约过期的重排队
  minis-pool stop                        停掉本机 worker
  minis-pool serve [--port 8790] [--token T]   给别的设备开领取口
  minis-pool worker --remote http://ip:8790 --token T   远程节点加入
"""
import json
import os
import signal
import sqlite3
import subprocess
import sys
import time
import urllib.parse
import urllib.request

DIR = os.environ.get("MINIS_POOL_DIR", "/var/minis")
DB = os.path.join(DIR, "pool.db")
PIDFILE = os.path.join(DIR, "pool.pids")
STOPFILE = os.path.join(DIR, "pool.stop")

SCHEMA = """
CREATE TABLE IF NOT EXISTS tasks(
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  label TEXT, cmd TEXT NOT NULL, state TEXT DEFAULT 'todo',
  lease REAL DEFAULT 0, attempts INTEGER DEFAULT 0, rc INTEGER,
  out TEXT, priority INTEGER DEFAULT 0, shard INTEGER DEFAULT 0,
  created REAL, updated REAL
);
CREATE INDEX IF NOT EXISTS idx_state ON tasks(state, priority);
"""


def conn():
    os.makedirs(DIR, exist_ok=True)
    c = sqlite3.connect(DB, timeout=30)
    c.row_factory = sqlite3.Row
    c.executescript(SCHEMA)
    c.execute("PRAGMA journal_mode=WAL")
    try:
        c.execute("ALTER TABLE tasks ADD COLUMN shard INTEGER DEFAULT 0")
    except Exception:
        pass
    return c


def die(m):
    print(m, file=sys.stderr)
    sys.exit(2)


def opt(args, name, default=None):
    if name in args:
        i = args.index(name)
        if i + 1 < len(args):
            return args[i + 1]
    return default


def cmd_add(c, args):
    if "--" in args:
        i = args.index("--")
        label = " ".join(args[:i]) or "task"
        cmd = args[i + 1:]
    else:
        label = args[0] if args else "task"
        cmd = args[1:]
    if not cmd:
        die("用法: minis-pool add <名字> -- <命令...>")
    shard = 0
    if "--shard" in cmd:
        i = cmd.index("--shard")
        try:
            shard = int(cmd[i + 1])
        except Exception:
            shard = 0
        cmd = cmd[:i] + cmd[i + 2:]
    n = time.time()
    c.execute("INSERT INTO tasks(label, cmd, created, updated, shard) VALUES(?,?,?,?,?)",
              (label, json.dumps(cmd, ensure_ascii=False), n, n, shard))
    c.commit()
    print("已入队 #%d %s" % (c.execute("SELECT last_insert_rowid()").fetchone()[0], label))


def _claim(c, lease, shard=None):
    now = time.time()
    if shard is None:
        sel = "(state='todo' OR (state='running' AND lease<?))"
        row = c.execute(
            "UPDATE tasks SET state='running', lease=?, attempts=attempts+1, updated=? "
            "WHERE id=(SELECT id FROM tasks WHERE " + sel + " "
            "ORDER BY priority DESC, id LIMIT 1) "
            "RETURNING id, label, cmd, attempts", (now + lease, now, now)).fetchone()
    else:
        row = c.execute(
            "UPDATE tasks SET state='running', lease=?, attempts=attempts+1, updated=? "
            "WHERE id=(SELECT id FROM tasks WHERE shard=? AND (state='todo' OR (state='running' AND lease<?)) "
            "ORDER BY priority DESC, id LIMIT 1) "
            "RETURNING id, label, cmd, attempts", (now + lease, now, int(shard), now)).fetchone()
    c.commit()
    return row


def _finish(c, tid, rc, out):
    c.execute("UPDATE tasks SET state=?, rc=?, out=?, lease=0, updated=? WHERE id=?",
              ("done" if rc == 0 else "failed", rc, out[-4000:], time.time(), tid))
    c.commit()


def _run_one(cmd, timeout=3600):
    try:
        p = subprocess.run(cmd, capture_output=True, text=True, timeout=timeout)
        return p.returncode, (p.stdout or "") + (("\n[stderr]\n" + p.stderr) if p.stderr else "")
    except FileNotFoundError:
        return 127, "命令不存在: " + cmd[0]
    except subprocess.TimeoutExpired:
        return 124, "超时 %ss" % timeout
    except Exception as e:
        return 1, str(e)


def cmd_worker(args):
    lease = float(opt(args, "--lease", "300"))
    shard = opt(args, "--shard")
    shard = int(shard) if shard not in (None, "", "-1") else None
    timeout = int(opt(args, "--timeout", "3600"))
    remote = opt(args, "--remote")
    token = opt(args, "--token", "")
    if os.path.exists(STOPFILE):
        os.remove(STOPFILE)
    if remote:
        base = remote.rstrip("/")
        hdr = {"X-Minis-Token": token} if token else {}
        while not os.path.exists(STOPFILE):
            try:
                req = urllib.request.Request("%s/claim?lease=%d" % (base, int(lease)), headers=hdr)
                body = urllib.request.urlopen(req, timeout=30).read()
                if not body:
                    time.sleep(1)
                    continue
                t = json.loads(body)
            except Exception:
                time.sleep(2)
                continue
            rc, out = _run_one(json.loads(t["cmd"]), timeout)
            try:
                req = urllib.request.Request(base + "/done", headers=dict(hdr, **{"Content-Type": "application/json"}),
                                             data=json.dumps({"id": t["id"], "rc": rc, "out": out}).encode())
                urllib.request.urlopen(req, timeout=30).read()
            except Exception:
                pass
            print("[remote] #%s %s -> %s" % (t["id"], t.get("label"), rc), flush=True)
        return
    once = "--once" in args
    idle = 0
    c = conn()
    while not os.path.exists(STOPFILE):
        row = _claim(c, lease, shard)
        if not row:
            if once:
                return
            idle += 1
            if "--drain" in args and idle > 5:
                return
            time.sleep(0.6)
            continue
        idle = 0
        cmd = json.loads(row["cmd"])
        t0 = time.time()
        rc, out = _run_one(cmd, timeout)
        _finish(c, row["id"], rc, out)
        print("#%d %s -> rc=%s %.1fs" % (row["id"], row["label"] or "", rc, time.time() - t0), flush=True)


def cmd_run(c_or_args, args=None):
    args = args if args is not None else c_or_args
    n = int(opt(args, "-w", "4"))
    lease = opt(args, "--lease", "300")
    timeout = opt(args, "--timeout", "3600")
    if os.path.exists(STOPFILE):
        os.remove(STOPFILE)
    here = os.path.abspath(__file__)
    procs = []
    extra = ["--drain", "--once"] if "--drain" in args else []
    shards = opt(args, "--shards")
    for i in range(n):
        sarg = []
        if shards:
            sarg = ["--shard", str(i % int(shards))]
        procs.append(subprocess.Popen([sys.executable, here, "worker", "--lease", lease,
                                       "--timeout", timeout] + sarg + extra))
    with open(PIDFILE, "w") as f:
        f.write("\n".join(str(p.pid) for p in procs))
    print("已起 %d 个 worker，Ctrl-C 结束" % n)
    try:
        while any(p.poll() is None for p in procs):
            time.sleep(1)
    except KeyboardInterrupt:
        open(STOPFILE, "w").close()
        print("已通知停止")
    for p in procs:
        try:
            p.wait(timeout=5)
        except Exception:
            p.kill()


def cmd_stop(c, args):
    open(STOPFILE, "w").close()
    killed = 0
    try:
        for line in open(PIDFILE).read().split():
            try:
                os.kill(int(line), signal.SIGTERM)
                killed += 1
            except Exception:
                pass
    except Exception:
        pass
    print("已发出停止信号（%d 个进程）" % killed)


def cmd_status(c, args):
    rows = c.execute("SELECT state, COUNT(*) n FROM tasks GROUP BY state").fetchall()
    d = {r["state"]: r["n"] for r in rows}
    total = sum(d.values())
    print("总 %d  待跑 %d  进行中 %d  完成 %d  失败 %d" % (
        total, d.get("todo", 0), d.get("running", 0), d.get("done", 0), d.get("failed", 0)))
    if total:
        r = c.execute("SELECT COUNT(*) n FROM tasks WHERE state='done'").fetchone()[0]
        print("完成率 %d%%" % int(r * 100.0 / total))


def cmd_list(c, args):
    st = opt(args, "-s", opt(args, "--state"))
    sql = "SELECT * FROM tasks" + (" WHERE state=?" if st else "") + " ORDER BY id"
    rows = c.execute(sql, (st,) if st else ()).fetchall()
    for r in rows:
        cmd = " ".join(json.loads(r["cmd"]))[:70]
        print("%-5d %-8s %-10s %s" % (r["id"], r["state"], r["label"] or "", cmd))
    print("共 %d 条" % len(rows))


def cmd_retry(c, args):
    now = time.time()
    if args and args[0] != "all":
        c.execute("UPDATE tasks SET state='todo', lease=0, attempts=0, updated=? WHERE id=?", (now, int(args[0])))
    else:
        c.execute("UPDATE tasks SET state='todo', lease=0, attempts=0, updated=? "
                  "WHERE state='failed' OR (state='running' AND lease<?)", (now, now))
    c.commit()
    print("已重新排队")


def cmd_serve(c, args):
    from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
    port = int(opt(args, "--port", "8790"))
    token = opt(args, "--token", "")

    class H(BaseHTTPRequestHandler):
        def _json(self, obj, code=200):
            body = json.dumps(obj, ensure_ascii=False).encode()
            self.send_response(code)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

        def _auth(self):
            if not token or self.headers.get("X-Minis-Token") == token:
                return True
            self._json({"error": "bad token"}, 403)
            return False

        def do_GET(self):
            if not self._auth():
                return
            up = urllib.parse.urlsplit(self.path)
            if up.path.startswith("/claim"):
                q = urllib.parse.parse_qs(up.query)
                lease = float(q.get("lease", ["300"])[0])
                cc = conn()
                try:
                    row = _claim(cc, lease)
                finally:
                    cc.close()
                if not row:
                    self.send_response(204)
                    self.end_headers()
                    return
                self._json({"id": row["id"], "label": row["label"], "cmd": row["cmd"]})
                return
            if up.path.startswith("/status"):
                cc = conn()
                try:
                    rows = cc.execute("SELECT state, COUNT(*) n FROM tasks GROUP BY state").fetchall()
                    self._json({r["state"]: r["n"] for r in rows})
                finally:
                    cc.close()
                return
            self._json({"name": "minis-pool", "claim": "/claim?lease=300", "done": "/done"})

        def do_POST(self):
            if not self._auth():
                return
            if not self.path.startswith("/done"):
                return self._json({"error": "not found"}, 404)
            try:
                n = int(self.headers.get("Content-Length") or 0)
                d = json.loads(self.rfile.read(n).decode("utf-8", "replace"))
                cc = conn()
                try:
                    _finish(cc, int(d["id"]), int(d.get("rc", 1)), d.get("out") or "")
                finally:
                    cc.close()
                self._json({"ok": True})
            except Exception as e:
                self._json({"error": str(e)}, 500)

        def log_message(self, *a):
            pass

    srv = ThreadingHTTPServer(("0.0.0.0", port), H)
    print("队列领取口已开：http://<本机IP>:%d/claim?lease=300" % port)
    print("别的设备：minis-pool worker --remote http://<本机IP>:%d --token %s" % (port, token or "-"))
    try:
        srv.serve_forever()
    except KeyboardInterrupt:
        print("已关闭")


def main():
    args = sys.argv[1:]
    if not args or args[0] in ("-h", "--help"):
        print(__doc__)
        return
    cmd = args[0]
    if cmd == "worker":
        return cmd_worker(args[1:])
    c = conn()
    table = {"add": cmd_add, "run": cmd_run, "status": cmd_status, "list": cmd_list,
             "ls": cmd_list, "retry": cmd_retry, "stop": cmd_stop, "serve": cmd_serve}
    fn = table.get(cmd)
    if cmd == "add":
        return cmd_add(c, args[1:])
    if not fn:
        die("未知子命令: %s" % cmd)
    return fn(c, args[1:])


if __name__ == "__main__":
    main()

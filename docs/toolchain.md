# 沙箱工具链

Agent 在 PRoot 里跑命令，rootfs 是一个精简 Ubuntu 24.04（noble），出厂只有 apt。工具链
由三层组成，目标是**用户第一次派活时命令行已经能用**，而不是让 Agent 现场装十分钟。

## 三层结构

| 层 | 位置 | 作用 |
| --- | --- | --- |
| 清单 | `/etc/minis/sandbox.conf` | 组 → 包 → 检查项。改这个文件就能增删，代码不用动 |
| 管理器 | `/usr/local/bin/minis-sandbox` | install / add / switch / versions / status / ready / doctor / mirror |
| 触发 | `SandboxToolchain`、`ToolchainBootstrap` | 启动后后台补齐；不阻塞首屏 |

清单在 App 资源里（`app/src/main/assets/default_mount/usr/local/bin/minis-sandbox` 的
`DEFAULT` 段），首次启动写到设备上。**改清单必须同时 +1 两处版本号**：
脚本里的 `CONF_VERSION`（提示老设备重写 sandbox.conf，旧文件自动备份）和
`ToolchainBootstrap.CATALOGUE_VERSION`（提示重新跑一遍 bootstrap）。

## 组

| 组 | 内容 |
| --- | --- |
| core | curl wget git jq yq tar rsync file tree… 核心命令行 + git-lfs / shellcheck / bat |
| search | ripgrep、fd、ag、plocate |
| python | python3 + pip + venv + dev |
| docs | poppler、qpdf、pandoc、pdfgrep、tesseract（中英）、思源字体 |
| media | ffmpeg、ImageMagick、ghostscript、mediainfo、sox、exiftool、webp、yt-dlp |
| net | dig、nc、socat、iproute2、mtr、httpie、ping、traceroute、whois |
| modern | miller（mlr，CSV/JSON 结构化处理）、gron（JSON 拍平）、delta（结构化 diff）、hyperfine（基准） |
| build | build-essential、cmake、clang、lld、ssl/zlib/ffi 头文件 |
| debug | gdb、strace、ltrace、lsof |
| archive | 7z、zstd、lz4、bsdtar |
| db | sqlite3、redis-tools、postgresql-client、mariadb-client |
| crypto | gnupg、openssl、age |
| node / ts / web / code | node+npm；typescript+tsx；prettier/eslint/pnpm；ast-grep（`sg`，结构化代码搜索/改写） |
| science / data | numpy pandas matplotlib scipy pillow openpyxl bs4 lxml pyyaml requests pypdf pdfplumber tabulate sympy；duckdb polars pyarrow xlsxwriter csvkit |
| agent / dev | httpx rich tqdm tenacity pydantic jsonschema jinja2 dotenv；pytest ruff black mypy ipython |
| uv | uv |
| offsec / offsec-py | 授权靶场用；**standard/full 别名会排除它们**，只有显式 `install offsec` 才装 |

## 版本策略

清单里**不写版本号**。默认装的是发行版 / PyPI / npm 的当前稳定版——这是兼容面最广的
选择，也是绝大多数任务直接能跑的版本。需要特定版本时由 Agent 按任务决定：

```sh
minis-sandbox versions pip:numpy          # 有哪些版本
minis-sandbox switch pip:numpy==1.26.4    # 切过去（pip 强制重装）
minis-sandbox switch nodejs=18.*          # apt 允许降级
minis-sandbox switch npm:tsx@4.7.0
minis-sandbox add 'pandas<3'              # 只是加约束，不换大版本
```

写死版本会让新任务被迫降级、镜像升级后装不上，所以清单只保证"有一套能用的"。

## 安装节奏

- 基础组（core/search/python/uv）先装，几分钟；失败就不继续，说明网络或源有问题，6 小时后再试。
- 标准集按 **4 组一批**装，每批单独写 marker（`etc/minis/.toolchain-full-<n>`）。
  手机在十几分钟里切后台/断网/被杀，只丢当前这一批，不会把前面装好的重装一遍。
- 全部成功才写 `etc/minis/.toolchain-full`，之后启动不再触发。
- 用户可随时 `minis-sandbox bootstrap --background` 手动重跑，日志在
  `/var/minis/workspace/.sandbox-bootstrap.log`。

## Agent 侧约定

`shell_execute` 的工具描述里写明了预装清单和三条命令，`minis-sandbox ready` 用退出码
回答"现在能不能直接用"。这样模型不会为了 `pip install requests` 白等两分钟，也不会因为
不知道 `switch` 而自己 `apt-get install` 一个降级包把依赖搞乱。

---
name: verify
description: Verify the 消防安全自查系统 web app against its design document and nfcc-spa.html prototype. Use for UI parity, desktop and mobile screenshot comparisons, or end-to-end checks of inspection, hazard repair, sign-off, and emergency receipt.
---

# 消防安全自查系统验证

以仓库 `prototype/nfcc-spa.html` 为界面基准。对照布局、样式、文案、控件、响应式和交互状态。以 `docs/消防安全自查系统设计.md` 的「开发与答辩验收」及前文流程规则核验业务。运行前读取两份文件的相关部分。

## 启动与诊断

在仓库根目录执行以下命令。使用 Java 17、Maven 和 Node.js 20 或 22。浏览器检查需要 Chrome 和 Playwright Core。

```powershell
Push-Location server
mvn package -DskipTests
Pop-Location
npm --prefix web ci
npm --prefix web run build
npm install --prefix server/target/browser --no-save --no-package-lock playwright-core@1.65.2
node verification/run.mjs doctor
```

已有前端依赖时可以直接执行构建。可用 `NFCC_JAVA`、`NFCC_CHROME` 指定可执行文件，用 `NFCC_BROWSER_DEPS` 指定已安装 Playwright Core 的包目录。Windows 沙箱限制回环连接时，通过环境的授权机制运行脚本。

脚本绑定 `127.0.0.1`，动态分配端口，启动新建的内存 H2 演示库、实际 Vite 构建预览和原型静态服务。诊断确认演示账户可用，账号通过同源 API 登录，并能读取已归档任务 `JC-001`。脚本打印本次证据目录，`result.json` 记录端口和诊断结果，`manifest.json` 记录构建与基准文件哈希、运行版本和比对时钟。

## 运行验证

```powershell
node verification/run.mjs visual
node verification/run.mjs journeys
node verification/run.mjs design
node verification/run.mjs all
```

- `visual` 逐页截图并比较 1440×900 与 390×844 下的原型和实现。两边同一角色、同一初始数据时间、同一浏览器设置。通过条件为零像素差异且页面无横向溢出。查看 `visual/results.json` 与成对的 `-prototype.png`、`-app.png`、`-diff.png`。保留完整页面和弹窗差分，指出实际差异所在的控件或区域。
- `journeys` 用浏览器提交实际表单、切换角色并检查操作后的状态。对照 [功能地图](features/README.md) 增补与任务相关的场景。保留 `journeys.jsonl` 和关键状态截图。
- `design` 调用真实服务，检查清单、工单、附件、权限、版本、防重、统计和配置快照。查看 `api-requests.jsonl` 中的角色、请求及状态码。要求持久化或 MySQL 证据时，另用隔离的文件数据库或独立 MySQL 库检查重启和启动迁移。
- `all` 先比对原型，再运行接口验收与浏览器走查。每轮执行会创建新的演示数据。子项失败时查看 `result.json`，其中的 `FAIL` 表示发现差异，`ERROR` 表示执行未完成。两者都会让进程返回非零退出码。

走查时应记录角色、起点、触发动作、可见状态与对应工单或任务编号。开发环境的附加入口、动态数据导致的差分和原型布局偏差，都应指出在截图中的位置与来源。新增比对项时保留原型源文件及零差异判定条件。

## 清理与证据

运行器负责结束它创建的浏览器、临时 HTTP 服务及 Java 进程。内存数据库随 Java 结束而释放。截图、上传的样例、接口记录和服务日志保存在此次打印的 `.audit/nfcc-verify-*` 目录。检查 `result.json` 及需要交付的截图在结束后仍可读。

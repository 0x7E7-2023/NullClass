# 移植上游教务适配器（批次十七 · 5 件新校 + 广东海洋大学跟进上游）

日期：2026-10-26　模式：sonnet 子代理移植 / 审计；任务卡与公共说明在 `.test/port-batch17/`（gitignore），各件冒烟 `.test/port-batch17/<key>/smoke.py`

上游快照从 `19a65bf`（10-19）快进到 `e15c627`（10-25），其间 16 个提交。
已移植件里只有 `GDOU` 有改动，本批已跟进。上游新增的学校里 CSU、ZUST、GZHMU 本批移植，
HBDFXY（裸 IP + 端口）、GZTCME、XSYU（超星）留给下一批；YNUFE 在 10-21 补齐开学日与校区判断，也在本批移植。

| key | 学校 | 上游（作者） | 平台 / 模板 | 要点 |
|---|---|---|---|---|
| `csu` | 中南大学 | `CSU/csu.js`（GaLeKu） | 强智 / `hnptc` | 统一认证 `ca.csu.edu.cn` 登录，教务 `csujwc.its.csu.edu.cn`（http）；表头星期日在最前；10 节写死 |
| `zust` | 浙江科技大学 | `ZUST/zust_01.js`（小漫君） | 正方 / `jsei` | WebVPN 子域名 `https-newjwxt-zust-edu-cn-443.webvpn.zust.edu.cn` 或校内直连；节次时间按校区取，自动选课最多的校区 |
| `ynufe` | 云南财经大学 | `YNUFE/ynufe.js`（AxelPLN） | 强智 | 上游 10-21 新增的开学日 / 周数与龙泉、安宁两校区自动判断 |
| `gzhmu` | 广州医科大学 | `GZHMU/gzhmu_01.js`（小漫君） | 强智 / `hnptc` | WebVPN 路径前缀或校内 `jwgl`；`*.webvpn` 子域名形式不支持（给提示）；`[01-03节]` 按上游逐项列举；16 节写死 |
| `nenu` | 东北师范大学 | `NENU/NENU_01.js`（dezige131） | 乘方新版 / `gxmu` | 节次时间读 `businessHours`；中午的第 13、14 节沿用教务节次号，排在第 12 节之后 |
| `gdou` 1.1.0 | 广东海洋大学 | `GDOU/gdou.js`（Mccurtain） | 正方 | 跟进 `3976cfa`：室外场地关键词「球场」→「场」；反代前缀兜底 |
| `gdou-wfw` | 广东海洋大学（校外通道） | `GDOU/gdou2.js`（Mccurtain） | 正方 / `gdou` 1.1.0 | 零信任通道 `wfw.gdou.edu.cn/https://jw.gdou.edu.cn/`；parse.js 与 gdou 除文件头外一致；上游插 iframe 的门户入口改为直接按前缀请求 |

## 过程

- csu、ynufe、gzhmu 三个移植代理中途撞上额度错误（429）。ynufe 当时已基本完成，主调度核对后直接收尾；
  csu、gzhmu 由新代理按现状接手。接手时发现 gzhmu 的 manifest 还是模板的、parse.js 有未定义变量、fixtures 一个都没写，csu 的 AUDIT.md 是模板整份拷贝。都已补完、重写。
- 本地自检工具 `check.js` 把 `https-` 开头的主机名误判成带协议，已改成 `/^https?:/`；应用侧的主机名校验不受影响。
- 子代理写 `analysis.md` 被工具拦下，分析内容并进了各件的 AUDIT.md。

## 审计

- zust、ynufe、nenu、gzhmu、gdou / gdou-wfw：reviewer 无发现。
- gzhmu 专门核了节次逐项列举（上游注释明写「不能将 01-03 擅自补为三节」）和相邻节次合并，两处都与上游一致。
- csu B1（主调度读代码确认）：周历第 1 周那一行没有日期时，开学日会静默顺延到后面的周（整学期错一周）。
  改为按周号 (N−1)×7 天倒推并提醒；整份周历没有周号时取第一个日期也加提醒。新增 `cal-week1-empty` / `cal-no-weekno` 两对 fixture。
  同族 hnptc / gzhmu 第一层只认第 1 周行，兜底路径本来就有「请核对」提醒，不受影响。

## 已知风险

- 全部无真机验证。csu 只见过 `csujwc` 这一台教务主机（豆包搜索核对），学生若被分到别的 `*.its.csu.edu.cn` 主机，请求会被白名单拦下。
- nenu 的第 13、14 节在课表网格里排在第 12 节之后，不在午间位置。数据和提醒时间是对的，只是显示位置不对。
- gdou-wfw 只认得 `login_slogin.html` 这一种登录页，其它登录页形态会落到「读不到学期」类报错（带重新登录提示）。

## 发布

- `index.json` 版本 `2026.10.26`，内置 121 → 127（6 件新增 + gdou 升 1.1.0）。
- 七件自检全部 PASS，冒烟全部 OK（csu 11 / zust 10 / ynufe 19 / gzhmu 21 / nenu 14 / gdou + gdou-wfw 18），`:importer:test --rerun` 全绿。
- 适配器库提交 `973eb2d`，CI run `40342476308` 通过，发出 `v2026.10.26`。

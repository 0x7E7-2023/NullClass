# 移植上游教务适配器（批次十八 · 5 件新校）

日期：2026-10-26 ～ 27　模式：sonnet 子代理移植 / 审计；任务卡与公共说明在 `.test/port-batch18/`（gitignore），各件冒烟 `.test/port-batch18/<key>/smoke.py`

上游快照仍是 `e15c627`（10-25），fetch 后没有新提交，已移植件不用跟进。

| key | 学校 | 上游（作者） | 平台 / 模板 | 要点 |
|---|---|---|---|---|
| `gztcme` | 贵州机电职业技术学院 | `GZTCME/gztcme.js`（Panda君） | 正方 `/jwglxt/` / `zust` | 节次时间读 `xskbcx_cxRjc.html`、按校区取，校区自动选课最多的；没有写死表，取不到用默认节次时间并提醒；地点只写教室名 |
| `hebeu` | 河北工程大学 | `HEBEU/hebeu.js`（Nanawwa） | 正方（站点根下）/ `jsei` | 上游 10 节表；校历只认周次连续且最大周 10～60；入口收紧到 `jwglxxfwpt.hebeu.edu.cn` |
| `cjlu` | 中国计量大学 | `CJLU/cjlu.js`（salt-fishes, ying-ck） | 正方 / `zust` | 模块根按 `/xtgl/ /kbcx/ /jzgl/` 切；上游 12 节兜底表；统一认证页 / `/sso/` 跳转页不发请求；多校区各取节次时间（上游只取第一个） |
| `jxfu` | 江西飞行学院 | `JXFU/JXFU_01.js`（dezige131） | `xsgrkbcx!…action` 族 / 取数自写，解析照 `scut` | 课表在页面源码 `var kbxx` 里，按括号配对取；上游没有开学日，加了可选的 `getKbRq.action` 探测，探不到按学期代码推算并提醒；上游 11 节表 |
| `tcu` | 天津城建大学 | `TCU/tcu_01.js`（星河欲转） | URP 新版 / `aufe` | 统一认证登录，教务 `jwxs.tcu.edu.cn`；节次时间读 `jcsjbs`；加了可选的 `/indexCalendar` 取开学日与总周数，取不到回落上游的 20 周 |

## 过程

- 任务卡原先把 `scheduleUrlHint` 写成一句话，cjlu 代理指出规范里它是「一键刷新时优先打开的课表页」，已全部改为课表页地址，大白话提示放进报错。
- 会话中途重启，后台代理丢失。核对磁盘：gztcme / cjlu / jxfu 已完成；tcu 代码与用例已完成但 AUDIT.md 大半是 aufe 原文；hebeu 只有 extract.js / parse.js，fixtures 为空、AUDIT.md 是 jsei 原文。两件各派新代理接手补完（tcu 补做变异时发现 `MAX_PERIOD` 一处改坏不变红，补了用例）。

## 审计

- gztcme、hebeu、tcu：reviewer 无发现。
- cjlu B1（主调度读代码确认）：集中实践课提醒直接拼课名，没截 20 字；认不出的周次原文、备注原文、学期名、校区名同样没截。超长时被 `warn()` 硬截，末尾的操作指引丢失。已全部走 `shortName`，`long-names` 用例补了 4 门 60 字实践课等，最长一条 113 字。
- jxfu B1（修复代理复现）：`(单)1-8周(双)9-16周`（无逗号、标记在前）退化成 1-16 周每周。改为「本段以标记开头时，后一个标记归下一段」；没有用「标记后紧跟数字就归后一段」，因为会把 `1-8周(单)9-16周(双)` 读错。新增 `weeks-prefix` 用例覆盖 7 种写法。
  只有一个标记的 `1-8周(单)9-16周` 仍按后缀读（1-8 单周 + 9-16 每周），已写进 AUDIT。

## 已知风险

- 全部无真机验证。
- `scut`（批次十四，已上线）有与 jxfu B1 相同的问题，本批没改：没有证据表明华南理工的教务会出这种写法，批次十一的「防御性」改动出过回归。
- jxfu 的课表页地址（`xsgrkbcx!getXsgrbkList.action`）、`getKbRq.action` 是否存在、`zcs` 第一个数是否另有含义，都是推断。
- hebeu、cjlu 只认一个教务主机，WebVPN 入口不支持。

## 发布

- `index.json` 版本 `2026.10.27`，内置 127 → 132。
- 五件自检全部 PASS，冒烟全部 OK（gztcme 11 / hebeu 14 / cjlu 13 / jxfu 11 / tcu 13），`:importer:test --rerun` 全绿。
- 适配器库提交 `df623ce`，CI run `40436184402` 通过，发出 `v2026.10.27`。

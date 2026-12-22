# 空课教务适配器规范 v1

> 本文件是**权威规范**。适配器作者只需要读这一份就能写出、测试、提交一个适配器。

适配器 = **一个目录 + 两段 JS**，没有任何 Kotlin / 原生代码。它既是随 APK 发布的内置适配器，
也是任何人都能 fork 的第三方库，还是用户能在应用里直接导入的 zip。

---

## 1. 包结构

```
<school-key>/
  manifest.json          必须
  extract.js             必须
  parse.js               可选（省略时 extract 的输出就是课表载荷）
  fixtures/              可选，但**合并进主线必须带**
    <case>.extracted.json  extract.js 的真实输出样例（脱敏）
    <case>.expected.json   对应的课表载荷期望值
```

一个 zip 里可以放**多个**学校目录（即整个库的压缩包），应用会逐个校验并列出让用户确认。

限制（应用强制）：单文件 ≤256KB、整包解压后 ≤2MB、条目 ≤64、包内文件最多 2 层目录、拒绝绝对路径 / `..` / 符号链接。

## 2. `manifest.json`

```json
{
  "specVersion": 1,
  "key": "my-univ",
  "name": "我的大学",
  "version": "1.0.0",
  "author": "你的名字",
  "homepage": "https://github.com/you/repo",
  "loginUrl": "https://jw.example.edu.cn/",
  "scheduleUrlHint": "https://jw.example.edu.cn/xkcx/kb",
  "minAppVersionCode": 11,
  "extract": "extract.js",
  "parse": "parse.js",
  "allowHosts": ["cas.example.edu.cn", "*.example.edu.cn"],
  "fixtures": [
    { "name": "基本表格", "extracted": "fixtures/basic.extracted.json", "expected": "fixtures/basic.expected.json" }
  ]
}
```

| 字段 | 必须 | 说明 |
|---|---|---|
| `specVersion` | ✔ | 必须是 `1`。高于应用支持的版本会明确提示「请升级空课」 |
| `key` | ✔ | `^[a-z0-9][a-z0-9-]{1,39}$`。**不能与已合并的适配器重复** |
| `name` | ✔ | 展示名，≤60 字 |
| `initial` | 官方库 ✔ | 学校名拼音首字母，单个大写字母 `A`-`Z`，学校列表按它分组。多音字按学校名的实际读音填（长春 → `C`、厦门 → `X`）。第三方库可省略，省略时应用按学校名自动推断 |
| `version` | ✔ | `x.y.z` |
| `loginUrl` | ✔ | 登录页或课表页；允许 http（会显示「不安全连接」标记）。声明 `startUrlPrompt` 时可以留空 |
| `startUrlPrompt` | | 地址由用户现场输入：应用先弹输入框，再把地址记成「一键刷新」的入口。给不针对具体学校的通用适配器用。**代价**：域名在打开前未知，OCR 桥（§5.1）只注入到已知域名，所以这类适配器拿不到 `__ncOcr`；这类适配器也**不会被自动提取**（`onPageFinished` 不代表课表已经渲染完成），由用户在课表显示后点「提取课表」 |
| `fallback` | | 兜底适配器：应用把它排在适配器列表最下方并附一句说明（正常找得到学校的用户不该被它分散注意力） |
| `scheduleUrlHint` | | 首次打开及一键刷新时（还没记住成功页面的情况下）优先打开的课表页。自装适配器的它必须与 `loginUrl` 同主机或命中 `allowHosts`，否则打开 `loginUrl`；安装确认与详情里会展示实际打开的地址 |
| `minAppVersionCode` | | 高于应用 versionCode 时明确报错而不是行为诡异；官方库热更新时只跳过这一个适配器（内置有旧版则沿用旧版），其余照常更新 |
| `extract` | ✔ | 包内相对路径，`.js` |
| `parse` | | 同上；省略时 extract 输出即载荷 |
| `allowHosts` | | 脚本需要额外请求的域名声明（只写主机名），同时用于桥注入与宿主下载课表图片，不控制 WebView 网络。允许 `*.学校.edu.cn` 这种至少三段的后缀通配（匹配该域及其所有子域）；`*.edu.cn` 会被拒绝。**安装前会展示给用户** |
| `fixtures` | | 回归用例；进主线必须带 |

未知字段会被忽略（向前兼容）。

## 3. 两段脚本的执行契约

### 3.1 运行环境

- `extract.js` 在**用户已手工登录的教务页面**里执行（同一页面主世界）。
- `parse.js` 在**同一页面**执行，输入是 `__ncInput`（extract 的原始输出字符串）。
- 脚本内容是**一个表达式**。用 `new Function` 编译执行，所以**语法错误会被捕获并回报**。
- 允许异步：返回值可以是 Promise，也可以自己调用 `__ncDone(json)`。
- 用 ES5 语法写（`Promise` 用原生即可，minSdk 26 的 WebView 都支持）。不要用箭头函数 / `let` / `const` / 模板串——旧设备 WebView 会挂。

### 3.2 宿主注入的全局

| 全局 | 说明 |
|---|---|
| `__ncInput` | `parse.js` 的输入：`extract.js` 的原始输出字符串 |
| `__ncDone(json)` | 提交结果并结束脚本 |
| `__ncError(msg)` | 报错并结束脚本 |
| `__ncCapabilities` | `{ specVersion, ocr, ask, ocrMaxPixels, ocrMaxCalls, askMaxCalls }`，先查再用 |
| `__ncOcr(input, options)` | 调用应用内 OCR，返回 Promise（见 §5.1） |
| `__ncOcrGrid(input, options)` | OCR + 应用的表格结构层，返回对齐后的网格（见 §5.1） |
| `__ncSelect / __ncConfirm / __ncPrompt` | 问用户一句话，返回 Promise（见 §5.2） |

`__ncDone` / `__ncError` 请直接按名字调用（不要写 `window.__ncDone`）：直接调用的回调只对本次运行有效，超时后迟到的结果会被丢弃。

三种结束方式任选：

```js
// ① 同步返回字符串
(function () { return JSON.stringify(payload); })()

// ② 返回 Promise
(function () { return fetch('/api/kb').then(function (r) { return r.text(); }).then(transform); })()

// ③ 多步异步：自己调 __ncDone
(function () {
  fetch('/api/term').then(function (r) { return r.json(); }).then(function (term) {
    return fetch('/api/kb?term=' + term.id);
  }).then(function (r) { return r.json(); }).then(function (data) {
    __ncDone(JSON.stringify(toPayload(data)));
  }).catch(function (e) { __ncError(e.message); });
})()
```

超时 30 秒；结果超过 16M 字符会报错（不会静默截断）。

### 3.3 网络

- **脚本约定**：只访问与 `loginUrl` 同源，以及 `allowHosts` 里声明的域（含 `*.学校.edu.cn` 后缀通配）；不得向其他域外发数据。
- **不自动断网**：自动提取、手动提取及提取后浏览都不拦截网页子资源或导航，也不包装、替换 `fetch`、XHR、WebSocket、EventSource、`sendBeacon` 等页面网络接口。网页自身的加载、登录跳转与提取脚本共用正常网络环境。
- **`allowHosts` 的实际作用**：声明脚本请求目标，并约束桥注入与宿主下载课表图片；它不是 WebView 请求拦截白名单，`scheduleUrlHint` 也不会被自动加入。图片下载会逐跳校验重定向目标，跨主机时为当前地址重新取 Cookie，不带出来源主机的 Cookie。
- **安全边界**：宿主不再以自动断网作为脚本安全措施。内置适配器靠逐个人工审计执行上述约定；自装适配器由用户在安装前查看域名与脚本并自行判断。适配器在主世界运行，同源读取（成绩、学籍、localStorage 令牌）本来就是其能力的一部分，不得滥用。

## 4. 课表载荷（脚本的输出）

```json
{
  "specVersion": 1,
  "kind": "schedule",
  "ocrAssisted": false,
  "warnings": ["开学日期无法从教务获取，已按最近的周一推算，请在学期管理里核对"],
  "terms": [
    {
      "name": "2026-2027 学年第一学期",
      "firstDay": "2026-09-07",
      "totalWeeks": 20,
      "periodTimes": [ { "periodIndex": 1, "start": "08:00", "end": "08:45" } ],
      "courses": [
        {
          "name": "高等数学A(一)",
          "teacher": "张三",
          "note": null,
          "blocks": [
            { "dayOfWeek": 1, "startPeriod": 1, "endPeriod": 2,
              "startWeek": 1, "endWeek": 16, "weekType": "ALL", "location": "教1-101" }
          ]
        }
      ]
    }
  ]
}
```

- 不需要写 UUID / 时间戳 / 颜色 / 节次表——应用补齐（`periodTimes` 缺省用默认节次表）。
- 校验规则：`totalWeeks∈1..30`、`dayOfWeek∈1..7`、`startPeriod≤endPeriod`、
  `weekType∈{ALL,ODD,EVEN}`、`startWeek/endWeek∈1..totalWeeks`、`name` 非空。
  违规会给出**带定位**的错误（「第 2 个学期的第 3 门课程缺少 name」）。
- 多学期：`terms` 是数组，一次给多个学期也可以。
- 用 OCR 生成的载荷请标 `"ocrAssisted": true`，应用会在导入预览里加一条固定的核对提示。
- **有推算出来的字段就用 `warnings` 说清楚**（数组，≤20 条、每条 ≤200 字，逐条原样显示在导入预览里）：

  ```json
  { "warnings": ["开学日期无法从教务获取，已按最近的周一推算，请在学期管理里核对"] }
  ```

  这一条很重要：**开学日期（`firstDay`）决定「现在第几周」**，今日页、提醒、小组件、
  周视图的列对齐全挂在它上面。教务给不出这个日期时你只能推算，但推算出来的值在库里
  和别的字段长得一模一样 —— 在这里如实说明，用户才有机会在导入前发现并去学期管理里改。

  预览里这几条会**单独成段并标明来源**（「以下说明由适配器（第三方脚本）提供，不是空课
  官方的判断」），和空课自己的提示分开显示 —— 用户必须能分清哪句是我们说的。所以：
  **不要在这里写广告、诱导点击或与核对无关的内容**，也**不要试图模仿空课自己的文案**
  （照抄「该课表由图片识别生成」这类固定提示只会让用户把你整段忽略掉）。

### 4.1 图片课表（`kind: "image"`）

课表本身就是图片时（青果部分学校），把图片交给应用识别：

```json
{
  "specVersion": 1,
  "kind": "image",
  "images": [ { "url": "https://jw.example.edu.cn/kb.png", "hint": "教学安排表" } ]
}
```

`url` 由宿主带 WebView 的 Cookie 下载（受 `allowHosts` 约束）；小图可直接给 `data`（base64 data URL）。
目前**只识别第一张**，给多张时校对页会提示用户核对。
应用会 OCR → 表格结构还原 → **叠回原图逐格校对** → 用户确认后才入库。

### 4.2 页面文本块（`kind: "boxes"`）

页面的正文结构**完全不可预期**时（没有可依赖的 DOM 结构、也可能换一套前端框架就失效），
不要试图在脚本里认表格——把页面量成一张「文字 + 坐标」的清单交出去：

```json
{
  "specVersion": 1,
  "kind": "boxes",
  "ocrAssisted": false,
  "pageWidth": 900,
  "pageHeight": 460,
  "boxes": [
    { "text": "周一", "x": 110, "y": 6, "w": 32, "h": 20 },
    { "text": "1-2", "x": 30, "y": 60, "w": 24, "h": 18 },
    { "text": "高等数学A(一)", "x": 110, "y": 46, "w": 64, "h": 18 },
    { "text": "1-16周", "x": 110, "y": 78, "w": 56, "h": 16 }
  ]
}
```

- 坐标是 **CSS 像素**，相对 `pageWidth`/`pageHeight` 描述的那块区域（留空则按文本框外接框推断）。
- 每个文本块放**一行文字**（一格里的课名/教师/周次/教室各算一块）。格子内部的行序 = 数组顺序无关，
  应用按 `y` 排序；多行文本节点合成一块也可以接受。
- 应用用**与 OCR 课表完全相同的表格结构层**还原课表：锚定星期表头行 → 7 列网格 → 节次列定行。
  所以这里不需要（也不应该）自己拼课程、周次、节次——那是应用的活。
- 上限：20000 个文本块、单块 120 字；坐标超出 `pageWidth`/`pageHeight` 也一样会被算进网格。
- 还原不可靠时应用**拒绝导入**并说明原因（「找不到星期表头行」「没有找到节次列（识别到 1 行）」等），
  带定位的信息比脚本自己猜一个结果有用。
- 文字是量出来的（不是识别的），所以标 `ocrAssisted: false`。应用仍会让用户核对后再入库。

这条链路的参考实现就是内置的**通用适配器**（`jw-adapters/universal`）：它不认学校、地址由用户输入，
extract 量文本框、parse 在「最像课表的那块」与「整页」之间挑一份，两者都不像课表时退回
`kind:"image"` 交给 OCR。

## 5. 宿主能力接口

适配器可以调用应用内的原生能力。**先查 `__ncCapabilities` 再调用** —— 桥只注入到已知域名，
拿不到时必须降级或明确报错，不要假设它一定在。

### 5.1 OCR

OCR 是应用内的原生能力，通过桥暴露给脚本：

```js
// 先查能力（未打包 OCR 的 ABI 上 ocr 可能为 false）
if (__ncCapabilities.ocr) {
  __ncOcr("https://jw.example.edu.cn/kb.png").then(function (r) {
    // r.boxes: [{ text, x, y, w, h, confidence }]
  });
  __ncOcrGrid(imageUrl).then(function (g) {
    // g.cells[row][col]、g.reliable、g.warnings、g.rowAnchors、g.colAnchors
  });
}
```

约束：

- 单次提取最多 **8 次**调用、单次 ≤15s。识别用的图 ≤4096×4096、总像素 ≤16M，超出时宿主先缩小再识别，返回的坐标与尺寸仍按原图。
- 桥只接受图片、**只回传文本与坐标**，不返回图片字节，也不能当通用 fetch 用。
- `__ncOcrGrid` 返回 `reliable: false` 时**不得据此生成课表**——要么改返回 `kind:"image"` 交给应用的校对流程，要么 `__ncError`。
- 图片可以是 URL（宿主带 Cookie 下载）或 `data:image/...;base64,...`（你自己从 canvas / `<img>` 取的）。
- `__ncCapabilities.ocr` 为 `true` 的条件是「设备打包了 OCR **且**桥已注入到当前页面」。
  宿主在跑用到 OCR 的脚本前会等桥就绪，但适配器仍必须处理 `false`（降级或明确报错），不要假设它一定是 `true`。
- `__ncOcr` / `__ncOcrGrid` resolve 的是**对象**（`r.boxes` / `g.cells`），不是 JSON 字符串。

### 5.2 提问（弹窗）

有些适配器得问用户一句才能继续（选学年学期、确认覆盖、补一个页面上没有的值）。
宿主提供三个提问接口，**结果都是受限的**——这是刻意的：

```js
if (__ncCapabilities.ask) {
  const index = await __ncSelect({
    title: '选择学期',
    message: '请选择要导入的学期',
    items: ['2026-2027 第一学期', '2025-2026 第二学期'],
    defaultIndex: 0
  });                                  // → 选中项下标；取消为 null
  if (index === null) return;          // 用户取消是正常结果，不是错误

  const ok = await __ncConfirm({ title: '导入 42 门课程？' });   // → true / false
  const year = await __ncPrompt({
    title: '起始学年', message: '例如 2025-2026 输入 2025', maxLength: 4
  });                                  // → 用户输入的字符串；取消为 null
}
```

| 接口 | 参数 | 返回 |
|---|---|---|
| `__ncSelect` | `title`（必填 ≤60 字）、`message`（≤300 字）、`items`（1–50 项，每项 ≤60 字）、`defaultIndex` | 选中项**下标**；取消 `null` |
| `__ncConfirm` | `title`、`message`、`confirmText`、`cancelText` | `true` / `false` |
| `__ncPrompt` | `title`、`message`、`placeholder`、`defaultText`（≤200 字）、`maxLength`（1–200，默认 100） | 用户输入的字符串；取消 `null` |

规则：

- **取消是正常结果**：`__ncSelect` / `__ncPrompt` 取消时 resolve `null`，`__ncConfirm` 取消时 resolve `false`。
  只有参数不合法、超过次数上限、桥不可用这三种情况才会 reject —— catch 到它们说明脚本写错了。
- **单次提取最多问 8 次**；参数超限会带定位报错（「title 太长（120 字，上限 60 字）」）。
- **`__ncSelect` 只回传下标**，不回传文本：脚本拿不到用户没选的东西。
- **弹窗抬头由应用渲染，适配器改不掉**。标题、说明、选项文本都来自脚本，所以应用固定显示
  「适配器「X」在向你提问」，`__ncPrompt` 还固定附一句「空课不会向你索要教务密码等账号信息」。
- **等用户回答的时间不计入脚本超时**（超时是为了兜住跑飞的脚本，不是催用户做决定），
  但单次提取的累计等待上限是 5 分钟。
- **提问只应该出现在 `extract.js` 里**：`parse.js` 在 CI 里用 Rhino 跑，那里没有桥也没有用户，
  它必须是纯函数。
- **能用页面解决的就别问**：用户此刻正开在教务页面上，让他自己在页面里切到目标学期、
  再点「提取课表」，往往比弹窗更清楚（他看得见自己选的是哪个学期）。

## 6. 库（第三方适配器仓库）

一个库 = 一个目录，结构就是本仓库根目录的 `jw-adapters/`：

```
index.json         库索引
<school-key>/      各适配器目录（结构见 §1）
README.md          可选
```

```json
{
  "specVersion": 1,
  "name": "某某的适配器库",
  "adapters": [ { "key": "my-univ", "name": "我的大学", "version": "1.0.0", "path": "my-univ" } ]
}
```

用户可以在应用里粘 GitHub 仓库地址（自动归一化到 `raw.githubusercontent.com/<owner>/<repo>/HEAD/index.json`）
或任意 `index.json` 链接，应用会列出适配器并逐个下载安装。**只允许 https**（debug 构建例外）。

## 7. 测试与提交

### 本地验证

```bash
./gradlew :importer:test
```

CI 会用 Rhino 在 JVM 上**真实执行**你的 `parse.js`，与 `fixtures/*.expected.json` 逐字段比对，
并对两段脚本做 ES5 检查。所以：

- `fixtures/` 里必须放**真实抓取**的 extract 输出（脱敏：删掉姓名、学号、身份证号）。
- `expected.json` 必须与你 `parse.js` 的实际输出一致（键顺序无关，数组顺序有关）。

> 例外：内置 `universal` 的 fixtures 目前是**合成的页面几何**（由
> `jw-adapters/universal/fixtures/generate.py` 生成），因为维护者手上没有可公开的真实教务页面。
> 它只保证「同样的输入永远得到同样的输出」；**换成真实 dump 才算数**，有真实页面时请替换，
> 顺带把几何也验一遍（真实教务表格的格子排版比合成数据脏得多）。

### 合并进主线

1. 在 `jw-adapters/` 下加你的目录，并在 `index.json` 里加一条；
2. `./gradlew :importer:test` 通过；
3. 提 PR，在 PR 描述里写清：学校、教务系统类型、取数方式（DOM / 接口）、请求了哪些域名；
4. **维护者会逐个人工审计**你的脚本全文与请求目标——这是内置适配器的信任来源。

### 用户自己导入

用户也可以把目录打成 zip 在应用里导入，或直接引用你的库。**这类适配器不经过审计**，
应用会在安装前明确提示「会读取你已登录的教务页面内容」并提供脚本全文查看。

## 8. 安全与隐私红线

- **不要碰凭证**：登录全程由用户在 WebView 手工完成，适配器不得读取、存储、上报账号密码。
  **提问接口同样不许用来索要凭据**：用弹窗问账号、密码、验证码、身份证号的一律拒绝合并 ——
  那是在应用自己的界面里钓鱼，用户会把账算在空课头上。
- **不要外发数据**：除课表接口外不得向任何域发送数据；`allowHosts` 只写你真的需要的域名。
- **不要埋点**：任何统计、上报、遥测都会被拒绝合并。
- 适配器在用户已登录的页面里运行，能力等同于该教务账号：**请只做取课表这一件事**。

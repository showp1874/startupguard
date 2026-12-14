# StartupGuard 仓库协作约定

## 代码提交
- 先开 issue 描述目标 App、版本与可复现证据，再建分支；分支名建议 `fix/<issue>-<topic>`。
- PR 正文写 `Fixes #<issue>`，合并方式用 Squash merge，保持 main 历史可线性回溯。
- 改规则集必须附实测证据：系统侧 `Start proc` 对照、冷启动耗时或组件清单来源。
- 白名单（neverSet）只能收紧误伤，不得为图省事把整个包名加进去。

## 构建与校验
- `./gradlew assembleDebug`，CI 在 push 到 main 时自动跑同样的任务。
- CI 会先断言 `Targets.packages()` 的注册表包名与 `META-INF/xposed/scope.list` 完全一致（modern API 不再用 `strings.xml` 声明作用域）；同时校验入口互斥（无 legacy `assets/xposed_init`）、Manifest 无 4 个 legacy meta-data、`android:description` 及其字符串资源存在。
- 出包后核对：文件体积、SHA-256、`aapt dump badging` 的 versionName/versionCode、
  签名证书串号必须与历史包一致（固定 keystore 在 `keystore/startupguard.p12`）。

## 设备操作
- 安装、覆盖安装、强停目标 App、改 LSPosed 作用域都属于改动设备状态，必须先问用户是否方便。
- 判定 hook 是否真生效，不能只看 LSPosed 作用域打勾；必须有系统侧进程/A/B 对照证据。
- 目标 App 升级后先跑 debug 包看 `tier=` 日志，再决定是否改主清单。

## 发布
- 每个版本在 `release-notes/` 留一份说明，`CHANGELOG` 追加一条。
- 收录仓只放 README 与 release APK；源码仓保留 `SOURCE_URL` / `SUMMARY` / `CHANGELOG`。

# 小服务构建与空间管理平台 · V1.0 本地仿真候选版

基线为提交 06 的 `1d13cec`。本版按题目十 FR-B-01 至 FR-B-06 实现本地流程，使用 JDK 17、Spring Boot 3.5、MyBatis、SQLite、Vue 3、Vite 和 Ant Design Vue。内置七个合成账号及逻辑设施，无需连接吾托帮。账号可自由切换，仅限本机使用，不承载真实数据。

[提交 07 至 12 索引](docs/验收/交付索引.md) · [自测与复现证据](docs/验收/实现与测试报告.md) · [七工具迁移](docs/验收/迁移对应表.md) · [设计 V2](docs/接口与数据库设计.md)

## 直接运行交付包

解压后从源码根目录执行下列命令。只需 JDK 17。首次使用单独的演示库，后续复用该路径可保留演示数据。

```powershell
java -jar target/service-spaces-1.0.0.jar --server.port=8767 --platform.data-path=data/demo-v1.db
```

浏览器打开 `http://127.0.0.1:8767/`。若端口已占用，将启动参数和浏览器地址一起改成空闲端口。停止时在启动控制台按 Ctrl+C。浏览器 Cookie 在同一主机的不同端口间可共用，多账号同时操作请分开浏览器配置或使用独立无痕会话。

## 构建与启动

准备 JDK 17、Maven、Node.js/npm。回归脚本需要 Python 3。实际版本见[验收记录](docs/验收/实现与测试报告.md)。以下命令在工程根目录运行，首次联网构建需要访问 npm registry 和 Maven Central。

```powershell
npm ci
npm run build
mvn package
java -jar target/service-spaces-1.0.0.jar
```

若 Windows 映射路径使 Maven 重打包时出现 `Unable to rename`，从根目录运行 `./scripts/package.ps1`，已缓存依赖时可加 `-Offline`。脚本在新临时目录安装依赖、构建并测试，输出至独立的 `target/service-spaces-…` 子目录。用该目录内 JAR 的实际路径替换启动命令中的路径。

打开 `http://127.0.0.1:8766/`。首次启动会生成 `data/platform.db`，并写入五条示例服务。需更换端口或数据路径时，参考[配置项说明](docs/配置项说明.md)。

前端开发时，保持后端运行，在另一终端执行 `npm run dev`，打开 `http://127.0.0.1:5173/`。使用非默认后端端口时，在两个终端设置相同的 `PLATFORM_PORT`。

## 演示路径

1. 切换到服务商「许诺」，配置协议、说明、附件和三类资源。选择半私有时勾选协作候选人并设定权限上限。保存草稿后重开核对，提交审核。
2. 切换到「平台管理员」审核通过。也可填写原因驳回，再以服务商身份修改并重新提交。
3. 切换到北辰客户「林晓」，在「设施管理」查看本机构的运行节点、逻辑存储与关联空间。可直接选用预置设施，也可申请新设施，切换为平台管理员批准后再使用。停用设施只暂停新开通，已有空间不受影响。
4. 从商城选择「项目交付协作」，选择本机构设施，逐人设置服务商权限。初始为不授权。核对确认页后同意协议并开通。已授权用户可从详情直接进入已有空间。共享模式由服务商提供设施，半私有与全私有使用客户机构设施。
5. 在「成员与角色」邀请本机构客户「陈禾」为编辑或只读成员。半私有空间负责人可在这里调整或撤销服务商访问权。升级前的空间保留原有权限，之后的撤销会持续生效。
6. 在事项清单设置负责人、截止日期和优先级，使用「调整事项」改派。两名编辑打开同一版文档，先后保存时，后保存者可核对最新正文并手动合并。冲突草稿仅在当前空间页面中保留，离开页面前请先处理。
7. 从商城详情分享服务，从空间的「分享与记录」分享授权入口。撤销陈禾权限后再次打开旧链接检查拒绝结果。微信跨设备收发待实测。
8. 切回「许诺」查看服务详情、访问记录和客户清单。停用服务后只禁止新开通。恢复后其他机构可开通。
9. 在「我的空间」用负责人账号停用、恢复或删除**可丢弃的测试实例**。删除后原入口失效，原始数据仍保存在本地库，不提供恢复入口。重新开通从当前模板建立新空间。

## 三轮完整验收

单独的测试环境需要已安装 Chrome，使用 `python -m pip install playwright==1.66.1 zxing-cpp==3.2.2 Pillow==12.2.0` 准备浏览器和解码工具。运行下列命令时保证端口空闲，输出路径尚不存在，Python 不使用 `-O`。脚本自己启停三次 JAR，每轮用 `target` 下新库，保存截图、请求及脱敏启动日志。第三轮另外测十次开通。历史验收证据位于 `docs/验收/证据`。使用 `package.ps1` 构建时，在下方命令末尾加 `--jar` 和脚本输出目录中的实际 JAR 路径。

```powershell
python scripts/acceptance.py --port 8768 --out target/acceptance-run
```

选做离线编译检查可运行 `python scripts/check_sdk.py "路径/JavaTool/repo"`。传入课程新框架样例的 repo 目录。平台适配源码位于 `sdk`，独立于本地包，实际网关和账号映射需授权环境。

## 回归与持久化

执行 `mvn test` 运行商城筛选单元测试及服务模块测试。服务模块测试为每个用例建立临时 SQLite 数据库。提交06的功能对应表、接口变更与验证记录从[核心模块开发记录](docs/提交06/核心模块开发记录.md)查阅。

在独立终端启动验收实例，再运行回归脚本。每轮验证使用单独的 SQLite 文件。

```powershell
java -jar target/service-spaces-1.0.0.jar --server.port=8767 --platform.data-path=target/verification.db
```

```powershell
python scripts/verify.py --url http://127.0.0.1:8767
```

记录脚本打印的 `PERSISTENCE_SPACE`。停止验收实例，用相同端口和数据库路径重启，再执行以下命令。将 `<空间ID>` 替换为刚才记录的值。

```powershell
python scripts/verify.py --url http://127.0.0.1:8767 --check-persistence '<空间ID>'
```

## 工程与材料

| 路径 | 内容 |
| --- | --- |
| `frontend/`、`index.html` | Vue 界面、服务表单、空间面板和 HTTP 客户端 |
| `src/main/java/local/platform/` | Spring Boot 入口、REST 接口、业务权限、数据结构和 SQLite 持久化 |
| `src/main/resources/` | 服务配置 |
| `pom.xml`、`package.json`、`package-lock.json` | 构建配置和依赖版本 |
| `scripts/verify.py` | 本地接口与持久化回归 |
| [接口与数据库设计](docs/接口与数据库设计.md) | 模块职责、REST 契约、状态转换和数据字典 |
| [依赖与许可](docs/依赖与许可.md) | 依赖版本、用途、许可证及核对依据 |
| [首次可运行记录](docs/首次可运行记录.md) | 构建、启动、回归和重启验证结果 

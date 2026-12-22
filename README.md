# 小服务构建与空间管理平台 · README V0.1

提交05｜第二周第一天｜2026 年 12 月 21 日

本工程沿用提交04的本地原型，提供「服务商配置服务 → 管理员审核上架 → 客户开通空间 → 管理成员并协作」流程。前端使用 Vue 3 和 Vite，后端使用 Spring Boot 和 SQLite。内置账号、商城与设施用于本地仿真。真实吾托邦的身份、商城和设施接口仍待联调。

## 构建与启动

准备 JDK 17 或兼容 Java 17 目标的较新 JDK、Maven、Node.js/npm。回归脚本需要 Python 3。实际验证版本见[环境搭建记录](docs/环境搭建记录.md)。以下命令在工程根目录运行，首次联网构建需要访问 npm registry 和 Maven Central。

```powershell
npm ci
npm run build
mvn package
java -jar target/service-spaces-1.0.0.jar
```

打开 `http://127.0.0.1:8766/`。首次启动会生成 `data/platform.db`，并写入五条示例服务。需更换端口或数据路径时，参考[配置项说明](docs/配置项说明.md)。

前端开发时，保持后端运行，在另一终端执行 `npm run dev`，打开 `http://127.0.0.1:5173/`。使用非默认后端端口时，在两个终端设置相同的 `PLATFORM_PORT`。

## 演示路径

1. 切换到服务商「许诺」，配置服务协议、空间模式和资源。保存草稿后提交审核。
2. 切换到「平台管理员」审核通过。也可填写原因驳回，再以服务商身份修改并重新提交。
3. 切换到北辰客户「林晓」或向南客户「周宁」，从商城选择服务，勾选协议并开通空间。
4. 进入空间编辑独立文档、发布消息并管理事项。林晓可邀请本机构客户「陈禾」为编辑或只读成员。
5. 切回「许诺」，停用并恢复服务。停用期间，客户仍可访问已有授权空间。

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
| [首次可运行记录](docs/首次可运行记录.md) | 构建、启动、回归和重启验证结果 |

压缩包根目录的 `提交05-验收索引.md` 记录基线 Git 完整提交编号。

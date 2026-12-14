# LAN Project

在一个仓库中维护 Python 脚本、Java 后端和 Vue 管理后台。

| 路径 | 用途 |
| --- | --- |
| `python/scripts/` | 可从命令行运行的 Python 脚本 |
| `python/requirements.txt` | Python 第三方依赖 |
| `java/pom.xml` | Java 17 Maven 工程配置 |
| `java/src/main/java/` | Java 源码 |
| `web/` | Vue 3 后台：登录、用户、角色、页面与菜单 |
| `web/openapi.yaml` | 管理后台接口契约和类型生成源 |
| `docs/setup.md` | 本地环境和开发说明 |
| [门店管理平台需求规格](docs/store-management-requirements.md) | 汽车美容门店 MVP、权限、导入规则及 AI 实现验收 |

## 快速运行

在仓库根目录打开 PowerShell。

```powershell
python .\python\scripts\hello.py
mvn -f .\java\pom.xml package
java -jar .\java\target\lan-project-0.1.0-SNAPSHOT.jar
```

Python 示例只使用标准库。Maven 首次构建可能需要联网下载插件。

Vue 后台的首次密码配置和启动步骤见 [管理后台本地启动](docs/setup.md#管理后台本地启动)。

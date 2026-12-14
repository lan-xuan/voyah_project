# 本地开发

## Python

当前环境验证使用 Python 3.11。在仓库根目录创建项目专用的虚拟环境，并将新增的第三方依赖写入 `python/requirements.txt`。

```powershell
python -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r .\python\requirements.txt
.\.venv\Scripts\python.exe .\python\scripts\hello.py
```

在 `python/scripts/` 下新增脚本。脚本包含可执行入口时，可以参考 `hello.py`。

## Java

使用 JDK 17 和 Maven 3.8 或更新版本。用 `mvn --version` 检查 Maven 实际使用的 JDK。

在 `java/src/main/java/io/github/lanxuan/lan/` 下添加 Java 源码。新增 Java 依赖时，编辑 `java/pom.xml`。添加测试时，使用 Maven 的 `java/src/test/java/` 目录。

```powershell
mvn -f .\java\pom.xml test
mvn -f .\java\pom.xml package
```

构建结果位于 `java/target/`。

## 管理后台本地启动

使用 JDK 17、Maven 和 Node.js。前端使用 Vite 6，已验证可在 Node.js 20.10.0 上运行，也支持 22.12.0 或更高版本。管理后台有独立的 `admin` Profile，不依赖 TPR。

配置写在仓库根目录下的 `config/application-admin.yml`，不需要设置启动环境变量。没有该文件时，复制 `config/application-admin.example.yml` 后修改；本地配置文件已被 Git 忽略，不要提交密码。使用 MySQL 时先按下文填写连接参数。

首次使用某个数据库时，在本地 YAML 中填写 `lan.admin.bootstrap-password` 来创建后台账号 `admin`。密码至少 12 字符且不超过 72 个 UTF-8 字节，没有默认密码。账号创建后可清空此项，重启不会覆盖已有密码。

在仓库根目录启动 Java。不指定 Profile 时默认启动 `admin`，Spring Boot 会读取外部 YAML：

```powershell
mvn -f .\java\pom.xml package
java -jar .\java\target\lan-project-0.1.0-SNAPSHOT.jar
```

另开一个终端，从仓库根目录启动 Vue：

```powershell
Set-Location .\web
npm ci
npm run dev
```

打开 `http://127.0.0.1:5173`（端口以 Vite 输出为准），使用 `admin` 登录。开发代理默认把 `/api` 转发到 `http://127.0.0.1:8080`，可通过 Vue 进程的 `LAN_API_TARGET` 覆盖。

- 用户管理支持搜索、分页、新建、编辑、角色分配、停用和密码重置；停用或重置密码会让旧会话失效。
- 只有管理员能访问管理接口。页面与菜单支持两级导航、排序、启停用和关联已有页面，不提供在线建页；普通角色的页面授权在角色管理中配置。
- 接口改动时同步更新 `web/openapi.yaml`；`npm run generate:api` 生成 TypeScript 类型，`npm run build` 完成生成、类型检查和打包。
- Flyway 自动建表。不覆盖数据库配置时使用 H2，文件位于启动目录下的 `data/lan-admin.mv.db`，适合开发或单实例运行。
- 部署时同域提供 `web/dist/` 和 `/api/`，前端路由回退至 `index.html`。启用 HTTPS，在外部 YAML 设置 `server.servlet.session.cookie.secure: true`，并配置登录限流、数据库凭据和备份。

### 使用 MySQL 8.0

1. 在管理员 PowerShell 中启动 MySQL 服务。从仓库根目录以 MySQL 管理员身份执行建库脚本，创建 `lan_admin` 空库。重复执行不会删除已有数据。

   ```powershell
   Start-Service -Name MySQL
   mysql -h 127.0.0.1 -u root -p --execute="source java/sql/mysql/create-database.sql"
   ```

2. 在 MySQL 客户端中以管理员身份创建项目专用账号。MySQL 会在生成账号时返回随机密码，请妥善保存。权限只授予该项目库。

   ```sql
   CREATE USER 'lan_app'@'127.0.0.1' IDENTIFIED BY RANDOM PASSWORD;
   GRANT ALL PRIVILEGES ON `lan_admin`.* TO 'lan_app'@'127.0.0.1';
   ```

3. 在 `config/application-admin.yml` 中填写连接参数，然后按上面的 `admin` Profile 步骤启动后端。若 MySQL 使用不同端口、账号或库名，修改对应值。

   ```yaml
   lan:
     admin:
       database-url: 'jdbc:mysql://127.0.0.1:3306/lan_admin'
       database-user: 'lan_app'
       database-password: ''
       bootstrap-password: ''
   ```

填入 MySQL 应用账号密码；新库的 `bootstrap-password` 是后台 `admin` 的初始登录密码，两者不是同一个配置。Java 首次连接 MySQL 时，Flyway 自动执行建表迁移并登记历史。**只手动执行建库脚本，不手动执行建表迁移。** 切换数据库不会复制旧数据，Vue 启动方式不变。

已有 MySQL 数据库可以继续使用原库名和账号：保留连接 URL 和账号，只将本地 YAML 的顶层配置键改为 `lan`。只有新实例才需要创建 `lan_admin`，改名不会迁移现有数据库。已有 H2 数据也不会自动迁移；若要继续使用旧数据，在本地 YAML 中将 `lan.admin.database-url` 指向原文件。

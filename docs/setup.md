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

使用 JDK 17、Maven 和 Node.js。前端使用 Vite 6，已验证可在 Node.js 20.10.0 上运行，也支持 22.12.0 或更高版本。`dev` 和 `main` 都会启用内部的 `admin` Profile，不依赖 TPR。

后端以 `java/src/main/resources/application.yml` 为入口，存放公共配置并默认使用 `dev`，不读取 `config/` 下的配置。

- `java/src/main/resources/application-dev.yml`：开发环境的数据库和会话配置。该文件被 Git 忽略；第一次使用可复制同目录的 `application-dev.example.yml`，再填写本机数据库参数。
- `java/src/main/resources/application-main.yml`：正式环境配置预留，默认要求 HTTPS 会话。数据库参数目前留空；正式使用前配置独立数据库、账号和密钥，并显式启用 `main`。不要同时启用 `dev` 和 `main`。

首次使用某个数据库时，在本地 YAML 中填写 `lan.admin.bootstrap-password` 来创建后台账号 `admin`。密码至少 12 字符且不超过 72 个 UTF-8 字节，没有默认密码。账号创建后可清空此项，重启不会覆盖已有密码。

在仓库根目录启动 Java。不指定 Profile 时使用 `dev`。修改开发配置后重启 Java 即可，不需要重新打包或设置环境变量：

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

3. 在 `java/src/main/resources/application-dev.yml` 中填写连接参数，然后按上面的步骤启动后端。若 MySQL 使用不同端口、账号或库名，修改对应值。

   ```yaml
   lan:
     admin:
       database-url: 'jdbc:mysql://127.0.0.1:3306/lan_admin'
       database-user: 'lan_app'
       database-password: ''
       bootstrap-password: ''
   ```

填入 MySQL 应用账号密码；新库的 `bootstrap-password` 是后台 `admin` 的初始登录密码，两者不是同一个配置。Java 首次连接 MySQL 时，Flyway 自动执行建表迁移并登记历史。**只手动执行建库脚本，不手动执行建表迁移。** 切换数据库不会复制旧数据，Vue 启动方式不变。

## 门店业务首次开通

1. 备份现有库并重新构建、启动后端。已有 Flyway 历史的库会自动运行门店 `V2` 迁移；若是此前手工建表且没有历史表，应先核验库结构与 `V1` 一致，再按 Flyway 基线方式处理，不要重跑 `V1` 或删除现有表。
2. 用平台管理员登录，在「用户管理」创建老板的普通账号并记下列表中的账号 ID。进入「门店工作台 → 开通门店」填写门店名称与老板账号 ID。
3. 用老板账号登录，在「门店工作台」进入对应门店，开通员工并录入项目、会员、物料和期初库存；也可下载 Excel 模板，上传预览后再确认。
4. 用员工账号登录后，可登记客户、手工开单，查看本人经办的消费。储值、积分、套餐开通、库存调整、Excel 导入和日报由老板操作。

实现分层及验收口径见 [门店需求规格](store-management-requirements.md)。外部平台、设备与实际支付渠道当前未接入。

已有 MySQL 数据库可以继续使用原来的连接 URL 和账号。只有新实例才需要创建 `lan_admin`，配置改名不会迁移现有数据库。已有 H2 数据也不会自动迁移；若要继续使用旧数据，在 `application-dev.yml` 中将 `lan.admin.database-url` 指向原文件。

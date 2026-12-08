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

在 `java/src/main/java/io/github/lanxuan/voyah/` 下添加 Java 源码。新增 Java 依赖时，编辑 `java/pom.xml`。添加测试时，使用 Maven 的 `java/src/test/java/` 目录。

```powershell
mvn -f .\java\pom.xml test
mvn -f .\java\pom.xml package
```

构建结果位于 `java/target/`。

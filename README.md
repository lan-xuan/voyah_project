# Voyah Project

在一个仓库中维护 Python 脚本和 Java 代码。Python 脚本可以单独运行，Java 代码通过 Maven 构建。

| 路径 | 用途 |
| --- | --- |
| `python/scripts/` | 可从命令行运行的 Python 脚本 |
| `python/requirements.txt` | Python 第三方依赖 |
| `java/pom.xml` | Java 17 Maven 工程配置 |
| `java/src/main/java/` | Java 源码 |
| `docs/setup.md` | 本地环境和开发说明 |

## 快速运行

在仓库根目录打开 PowerShell。

```powershell
python .\python\scripts\hello.py
mvn -f .\java\pom.xml package
java -cp .\java\target\classes io.github.lanxuan.voyah.Main
```

Python 示例只使用标准库。Maven 首次构建可能需要联网下载插件。

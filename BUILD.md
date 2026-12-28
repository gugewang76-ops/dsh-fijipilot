# 构建及本地检查

使用者可直接安装预编译包和随附助手。以下供从源码复核的人使用。需要完整项目源码，安装后的 DSH 包不包含测试和 Java 源码。所有测试请使用独立配置。没有安装依赖的生命周期脚本。

## 从源码构建

在仓库根目录，使用 JDK 17、ImageJ 1.54p 的本地 `ij.jar`、Node.js 24 和 npm。以下命令适用于 Linux 下的 Bash。Java 编译目标为 Java 8。JAR 中不包含 Fiji、ImageJ 或系统 JDK。

```bash
export IJ_JAR="/path/to/ij-1.54p.jar"
java fiji/Build.java "$IJ_JAR"
(cd companion && sha256sum --check SHA256SUMS)
npm ci --ignore-scripts
npm run build
REQUIRE_COMPANION=1 npm test
npm run archive
```

- `fiji/Build.java` 读取 `fiji/src`、`fiji/resources` 和菜单注册文件，按固定次序与时间戳打包，更新 `companion/FijiPilot_Assistant.jar` 及校验文件。统一 JDK 版本再比较编译结果。
- `scripts/build.mjs` 将前端写入 `lib/client.js`。运行时宿主由 DSH 提供。预编译包依靠 `package.json` 里的文件白名单分发。`npm run archive` 在临时目录统一包内文件权限，然后调用 `npm pack --ignore-scripts`。
- 构建使用已有数值权重，不在安装或启动时训练、执行外部 Python 或联网下载模型。训练数据不随仓库发布。署名、适用限制见 [THIRD_PARTY.md](THIRD_PARTY.md)。

## 回归测试

在全新临时目录运行。桌面检查还需要 GNU coreutils、Xvfb、xauth 及中文字体。脚本保留结果目录供检查。运行前可将 `TMPDIR` 指向自己的临时工作目录。

```bash
bash scripts/check-fiji.sh
# 需要测试 ImageJ 菜单和桌面交互时改用下行，包含上行的检查
bash scripts/check-fiji.sh --desktop
```

桌面测试通过隔离的 ImageJ 实例和程序化窗口操作检查输入、手工修正、保存、异常和撤销。测试样例为合成数据。验证真实标注时，按[操作指南](GUIDE.md)分别打开原始图及独立标签，运行「对照标注」。本地回归不下载公开研究数据，不复现所有研究数据集的指标。

## 在新 DSH 配置中检查

用本地生成的 `.tgz` 安装，打开像析面板。先看未连接提示，再启动 Fiji 助手，手动启用连接。验证 IF 合成样例在改变最小面积后会更新计数，WB 合成样例能显示逐道净灰度比值，读取手工编辑后不会覆盖尚未处理的草稿。断开助手后应回到等待连接状态。使用「请 DSH 分析」涉及已配置的模型，不能用正常连接状态代替模型调用验证。

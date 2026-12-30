# 构建及本地检查 · 0.9.2

使用者可直接安装预编译包和随附助手。以下供从源码复核的人使用。需要完整项目源码，安装后的 DSH 包不包含测试和 Java 源码。所有测试请使用独立配置。没有安装依赖的生命周期脚本。

## 从源码构建

在含 `package.json` 与 `fiji` 子目录的仓库根目录，使用 JDK 17、ImageJ 1.54p 的本地 `ij.jar`、Node.js 24 和 npm。以下命令适用于 Linux 下的 Bash。Java 编译目标为 Java 8。JAR 中不包含 Fiji、ImageJ 或系统 JDK。

```bash
export IJ_JAR="/path/to/ij-1.54p.jar"
java fiji/Build.java "$IJ_JAR" companion
(cd companion && sha256sum --check SHA256SUMS)
npm ci --ignore-scripts
npm run build
REQUIRE_COMPANION=1 npm test
npm run archive
```

- `fiji/Build.java` 读取 `fiji/src`、`fiji/resources` 和菜单注册文件，按固定次序与时间戳打包，更新 `companion/FijiPilot_Assistant.jar` 及校验文件。统一 JDK 版本再比较编译结果。
- 0.9.2 构建时核验 U2OS、多尺度组织核、亮膜整细胞与新增 proSPC 复核和点选权重的 SHA-256。更换权重前需重新验证和更新版本。
- 在仓库根目录运行的 `scripts/build.mjs` 将前端写入 `lib/client.js`。运行时宿主由 DSH 提供。预编译包依靠 `package.json` 里的文件白名单分发。`npm run archive` 在临时目录统一包内文件权限，然后调用 `npm pack --ignore-scripts`。
- 前端页眉、页脚和助手下载卡片的版本均由构建脚本读取 package.json 后写入。请在本机安装测试中检查打开的页面和实际已连接助手。
- 打包前请确保 PATH 含 JDK 的 javap。归档程序会读取 JAR 内 lens.Preview 的版本常量，与实际前端和 package.json 的版本号比较。即使旧版 JAR 和它的摘要互相匹配，版本不一致也会拒绝归档。归档程序同时核对安装首页的标题和本地安装命令。建议从 tgz 解包再次校验附件并安装测试。
- 构建使用已有数值权重，不在安装或启动时训练、执行外部 Python 或联网下载模型。训练数据不随仓库发布。署名、适用限制见 [THIRD_PARTY.md](THIRD_PARTY.md)。

## 回归测试

以下命令在仓库根目录执行，测试使用新建临时目录。桌面检查还需要 GNU coreutils、Xvfb、xauth 及中文字体。脚本保留结果目录供检查。运行前可将 `TMPDIR` 指向自己的临时工作目录。

```bash
bash scripts/check-fiji.sh
# 需要测试 ImageJ 菜单和桌面交互时改用下行，包含上行的检查
bash scripts/check-fiji.sh --desktop
```

桌面测试通过隔离的 ImageJ 实例和程序化窗口操作检查输入、手工修正、保存、异常和撤销。测试样例为合成数据。验证真实标注时，按[操作指南](GUIDE.md)分别打开原始图及独立标签，运行「对照标注」。本地回归不下载公开研究数据。公开图像的评估口径、回放分组和失败案例见 [VALIDATION.md](VALIDATION.md)。

如需复现横带的合成压力测试，先从源码完成上述构建，再运行以下命令。第二个参数为起始索引，第三个参数为每类图数。将第一个参数 `-` 换为已准备好的公开 WB 核对目录，可另读 `TIFF/M01.tif` 至 `M14.tif` 和 `positions.csv`。后者采用早期 WB 核对包的表结构，第 1 列图号、第 2 列为 row、第 8 至 11 列为作者框的左上角 x、y 与宽高，单位为像素。没有外部数据时仅运行合成部分。

```bash
checkdir=$(mktemp -d)
cp="$IJ_JAR:companion/FijiPilot_Assistant.jar:$checkdir"
javac --release 8 -encoding UTF-8 -cp "$cp" -d "$checkdir" fiji/test/lens/{HorizontalBandsTest,BandValidation}.java
java -Xmx960m -Djava.awt.headless=true -cp "$cp" lens.BandValidation - 500 80
```

## 在新 DSH 配置中检查

用本地生成的 `.tgz` 安装，打开像析面板。先看未连接提示，再启动 Fiji 助手，手动启用连接。验证 IF 合成样例在改变最小面积后会更新计数，单排 WB 能显示逐带净灰度，双排样例可核对配对比值，读取手工编辑后不会覆盖尚未处理的草稿。另用灰度亮膜图试一次「亮膜整细胞」，在 Fiji 确认点选草稿再撤销。WB 有单带提示时改动矩形，核对旧读数清除、重新试算、确认和撤销。断开助手后应回到等待连接状态。使用「请 DSH 分析」涉及已配置的模型，不能用正常连接状态代替模型调用验证。

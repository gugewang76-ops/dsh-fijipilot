# 像析 · FijiPilot 0.9.2

像析让 DeepSeek Harness（DSH）连接同一台电脑上正在运行的 Fiji / ImageJ。用 DSH 选图、发起预览、查看摘要，在 Fiji 直接改 ROI、调阈值、检查原始像素、保存模板和复核整批结果。分割和测量可以离线运行，无需 Python 或显卡。

**供科研辅助，自动结果需要人工核定。** 肺组织 proSPC 弱信号在一组 21 张既有图中只匹配到 **44 / 91**。粘连可能少算，断膜可能多算。WB 的自动候选和单带提示都可能选错峰。请检查未提示区域、保留原图与复核记录。标明非商业的组织模型仅限非商业研究。不可用于临床判断。

[下载 0.9.2 和校验文件](https://github.com/gugewang76-ops/dsh-fijipilot/releases/tag/v0.9.2) · [分步操作](GUIDE.md) · [实测与失败案例](VALIDATION.md) · [数据去向](PRIVACY.md) · [署名与限制](THIRD_PARTY.md)

## 0.9.2 更新

- 浅蓝色简洁页把图片和测量预览放在一起。进阶功能可从「更多工具」进入。
- WB 自动寻找横向条带。在助手或 Fiji 原图上直接拖动、缩放、补画和撤销。相邻信号可能被合在一起，竖虚线表示待核对的分界。
- 复测 [14 张公开 WB 裁图](https://doi.org/10.17632/pxgrdgpgg9.1)，自动框中心落入作者测量区的有 156 / 168 个位置，其中 143 个框的交并比达到 0.50。其余 12 个位置只显示间距提示。测量位置不能证明条带阳性，仍需核对上样顺序、饱和和背景。

![Fiji 中的 WB 直接调框与灰度预览，合成图](screenshots/fiji-wb.png)

## 第一次连接或从旧版升级

1. 在 DSH 社区插件市场搜索 `像析` 或 `FijiPilot`，核对维护者 `gugewang76-ops`，安装或更新到 0.9.2。若市场仍显示旧版，可从上方发布页下载 `dsh-fijipilot-0.9.2.tgz`，在下载目录执行下面的命令。使用命名配置的用户请指定原来的配置。
2. 在像析面板展开安装说明，点「下载配套 JAR」，或从同一版本的发布页取得 `FijiPilot_Assistant.jar`。关闭 Fiji，把原助手备份到插件目录以外，放入新助手到 Fiji 的 `plugins` 目录，只留一个版本。启动 Fiji。首次安装和换版需要重启，后续可复用已打开的进程。已有工作请先保存。
3. 在 Fiji 点 **Plugins → FijiPilot → FijiPilot Assistant**，右上角点「连接 DSH」。DSH 面板可自动重连。建议两端都用 0.9.2。
4. 先用 IF 或 WB 合成示例熟悉控件。分析自己的图时，在 Fiji 打开原始数据，核对通道、位深、层面、时间和标尺。进入专用复核页后可留在 Fiji 完成余下步骤。

```sh
dsh plugin add ./dsh-fijipilot-0.9.2.tgz
```

宿主声明范围为 `>=0.3.0-rc.4 <0.4.0 || 0.4.0-rc.1 || 0.4.0-rc.2`。请在同机、同一系统账户下使用。远端 DSH 无法用本地回环连接个人电脑的 Fiji。也可以只安装助手，独立使用本地分析功能。个人反馈、研究图和 Fiji 程序均不随安装包提供。

## 先看图，再核对

- **WB** 选「WB 条带」→「用 Fiji 当前图」或「打开图片」。核对条带框和净灰度，点柱子选中对应条带。拖框内移动，拖边或角缩放。单排图可在空白处补画，也可删除误检。点「框一排」再框住整排信号，重新识别局部。
- **原图** 点「Fiji 原图」，可在原来的 ImageJ 窗口调框。按 Esc 结束。底图与原有选区不改写。双排图先核对目标和内参顺序。尺寸不同的框要核对覆盖范围，必要时在图右上角「…」统一尺寸、显示背景框。
- **IF** 选「IF 荧光」。拖框限定区域，滑动阈值看蓝色覆盖范围，松手按筛选规则重算。选择「更多工具」进入计数复核、手工分合、模板和批量。
- **DSH** 连接后选图或切换图。预览自动同步，单排 WB 可查看逐带净灰度。导出、个人纠错与记录模板仍在 Fiji 核定。

## 进阶分析

| 目标 | 在 Fiji 中操作 | 实测与边界 |
|---|---|---|
| 弱 proSPC 查漏 | 「个人模型 → 肺组织 proSPC 2」，按真实通道选 DAPI 与 proSPC。查看未计入候选，手点目标内部试画，再核对周边。 | 在 31 张旧图中，用标注生成的偏心内部点试画，匹配从 242 提高至 501 / 704。点位来自参考标注，不能当作全自动成绩。 |
| 粘连细胞 | 亮膜包住暗细胞时，手选「亮膜整细胞」。在「分合建议」查找边界并显示备查。用双点、画线或手选相邻对象决定怎么改。 | 新来源的 5 段上皮组织影像取 15 帧，在有标注的范围内实例 F1 为 0.784。细胞中心分歧只标位置。未定计数留空，不能填 0。 |
| 学习本人的纠错顺序 | 按实验与通道选择个人库，明确采纳、修改或拒绝，再点「学习本图复核」。换图用「只排复核顺序」，查看「排序依据」。 | 仅浏览、跳过、撤销不作为新反例。用真实图的标注模拟反馈时，跨图排序没有稳定获益。证据不足时保持原序。 |
| WB 漏带和灰度 | 「整膜扫描与查漏 → 单带复查」。并排核对原框、试算框、逐行均值和两侧背景。手调后重新试算、确认，再逐行勾选。 | 24 张图的 277 处弱带粗读位置，初扫覆盖 88 处，模拟确认所有允许的提示后覆盖 196 处。缺少专家逐带标注，不能由此推断准确率。 |

另可手选 U2OS 配对整细胞、多尺度 DAPI 核、含核外扩估计区，或在 WB 中逐道选峰。测量通道可与定位通道不同。32 位灰度的整细胞与核区测量保留原始小数和负值。显示拉伸与定位副本不用于代替原始读数。

## 更多分析方式

| 目标 | 从哪里开始 | 需要确认 |
| --- | --- | --- |
| IF 区域强度、面积率、颗粒数 | 建立 IF 预览，选择或手绘分析区，对比 Otsu、Triangle 和 Li | 计量通道、分母、背景、粒径和触边规则 |
| 核区与粘连核 | 在 Fiji「视觉分割」选择核区模型，或在「分析」勾选粘连核、密集核 | 对照编号图，核实漏核和过度拆分 |
| 核引导整细胞 | 打开「核引导与个人模型」，选择核和胞质通道 | 在「计数复核」查漏、疑点试画、手绘或双点试分，必要时逐块查看全图 |
| 双通道 IF | 打开「同区双通道」，设定两个下限和对象阳性占比 | 分别核对像素重叠与双阳性对象，先检查配准和串色 |
| 规则 WB 条带 | 建立 WB 预览，选择明暗方向、排数与泳道数 | 确认目标、内参、背景及同一排的框大小 |
| WB 整膜 | 点「整膜扫描与查漏」，选择各排并逐道核对 | 核实上样表、漏带、空道、灰度截断和曝光，按需要选择同膜内参 |
| 示范与批量 | 在 Fiji 录制工作流，整理复核点，另存后试跑前 5 张 | 对同批样本使用一致规则，逐图确认不确定结果 |

<details>
<summary>查看 Fiji 和 DSH 的实机界面（合成示例）</summary>

![DSH 单排 WB 逐带净灰度](screenshots/wb.png)

![Fiji 荧光阈值滑杆与阳性覆盖预览](screenshots/fiji-if.png)

![DSH 颗粒数与荧光强度摘要](screenshots/if.png)

</details>

## 哪些操作需要我确认

- 本机 AI 和传统算法可以生成预览。用「疑点试画」或「点选预览」时，点右侧缩略图可对比两版轮廓的原始均值和积分。未采纳的草稿不计入结果。
- 「逐块查漏」能覆盖未标记区域。点轮廓内部，再明确点「核定」才会列入额外的人工核定子集。主表保留全部编号。逐块查看、保留原状、跳过、单独核定与学习分开记录。个人模型按实验隔离，可以只调整复核顺序。历史反馈不足或留出比较没有改善时，相似对象的优先级不变。
- 在 Fiji 手动确认模型学习、工作流运行、导出和整膜内参。只点「打开工作流」不会开始批量处理。像析对话工具无法远程运行任意宏。
- 原图像素留在 Fiji。向 DSH 模型提问、使用聊天工具或把信息贴入对话时，文字或部分测量数据可能交给配置的模型服务。请先去标识化。

## English quick start

FijiPilot connects a local DeepSeek Harness workspace to a Fiji process on the same computer. Install FijiPilot through the DSH community marketplace or use the release tarball with the command above. Put `FijiPilot_Assistant.jar` in Fiji's `plugins` directory and restart Fiji once. Choose **Plugins → FijiPilot → FijiPilot Assistant**, select **连接 DSH** at the top right. The local DSH panel reconnects automatically. The analysis interface is in Chinese.

The plugin supports interactive Western blot densitometry and immunofluorescence measurements, single-cell review, paired channels and reusable workflows. Inspect proposals against the original acquisition before accepting results. Manual review is required. On 21 previously examined lung fields, 40 of 91 weakly labelled proSPC objects matched with the tissue method and 44 matched with the optional second specialist model. Precision fell from 82.5% to 79.1%. Crowded cells and blot panels can produce both missed and duplicate detections. Research use only. Tissue-specific models are for non-commercial research only. See [validation](VALIDATION.md), [privacy](PRIVACY.md) and [credits](THIRD_PARTY.md). The release contains the compiled client and companion. No research images or personal profiles are bundled.

## 构建与验证

发行版附配套助手、可选示例模板和 SHA-256 校验文件。开发者可按[构建及测试说明](BUILD.md)复核源码。项目未声明通用开源许可，第三方数据与模型按各自许可使用。

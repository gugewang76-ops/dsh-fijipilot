# 像析 · FijiPilot 0.9.0

用 DeepSeek Harness 控制同一台电脑上已经打开的 Fiji / ImageJ。可在 DSH 里选图、改参数、看读数，在 Fiji 工作副本上检查原图、调整 ROI 和阈值、确认批量处理。桌面端内置轻量模型，不需要另外安装 Python、CUDA 或下载权重。

**科研辅助版，自动结果需要人工核定。** 弱染、不规则细胞、粘连和整膜排版均可能造成漏检或误判。实测肺组织 proSPC 弱标记组只匹配到 40/91 个参考对象，HeLa 专家标注组整细胞 F1 为 0.729。WB 灰度复算一致，拼版中仍有漏带和同位置重复检出。请保留人工复核，勿用于临床判断。组织模型仅限非商业研究。请先看[验证结果与局限](VALIDATION.md)、[数据去向](PRIVACY.md)和[研究数据及模型署名](THIRD_PARTY.md)。

[安装包与校验值](https://github.com/gugewang76-ops/dsh-fijipilot/releases/tag/v0.9.0) · [详细操作指南](GUIDE.md) · [常见问题](GUIDE.md#常见问题)

## 第一次使用

1. 在 DSH 插件市场中搜索「像析」或 `dsh-fijipilot`。若所在市场尚未同步，可直接用下方命令安装预编译包。使用与当前工作区相同的 DSH 配置。
2. 在 DSH 的工作区打开「像析」，点「下载配套 JAR」。也可以从同一发布页下载 `FijiPilot_Assistant.jar`。将它放入 Fiji 安装目录下的 `plugins` 文件夹，只保留一份像析助手。第一次安装或更新后重启 Fiji。
3. 在 Fiji 选择 **Plugins → FijiPilot → FijiPilot Assistant**。进入「助手」，点「启用 DSH 连接」。在 DSH 点「刷新」看到“Fiji 已连接”后选图。之后可直接复用这个 Fiji 进程。
4. 首次试用，先点「打开 IF 合成示例」或「打开 WB 合成示例」。真实图片请先在 Fiji 打开，确认通道、Z/T 位置、像素尺寸和位深。数据更适合在同机、同一系统用户下处理。

```sh
dsh plugin add https://github.com/gugewang76-ops/dsh-fijipilot/releases/download/v0.9.0/dsh-fijipilot-0.9.0.tgz
```

插件声明的宿主范围为 `>=0.3.0-rc.4 <0.4.0`。建议两端都使用 0.9.0。DSH 若部署在另一台服务器，无法直接连接你电脑上的 Fiji。需要离线使用时，单独安装 JAR 即可在 Fiji 使用本地分析和复核。

## 选择分析方式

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
<summary>查看 DSH 实机界面（合成示例）</summary>

![IF 参数和测量预览](screenshots/if.png)

![WB 泳道和内参比值](screenshots/wb.png)

</details>

## 哪些操作需要我确认

- 本机 AI 和传统算法可以生成预览。用「疑点试画」或「点选预览」时，点右侧缩略图可对比两版轮廓的原始均值和积分。未采纳的草稿不计入结果。
- 「逐块查漏」能覆盖未标记区域。点轮廓内部，再明确点「核定」才会列入额外的人工核定子集。主表保留全部编号。逐块查看、保留原状、跳过、单独核定与学习分开记录。个人模型按实验隔离，可以只调整复核顺序。历史反馈不足或留出比较没有改善时，相似对象的优先级不变。
- 在 Fiji 手动确认模型学习、工作流运行、导出和整膜内参。只点「打开工作流」不会开始批量处理。像析对话工具无法远程运行任意宏。
- 原图像素留在 Fiji。向 DSH 模型提问、使用聊天工具或把信息贴入对话时，文字或部分测量数据可能交给配置的模型服务。请先去标识化。

## English quick start

FijiPilot connects a local DeepSeek Harness workspace to a Fiji process on the same computer. Install the release tarball with the command above. Put `FijiPilot_Assistant.jar` in Fiji's `plugins` directory and restart Fiji once. Choose **Plugins → FijiPilot → FijiPilot Assistant**, open **助手** and select **启用 DSH 连接**. Refresh the FijiPilot workspace. The analysis interface is in Chinese.

The plugin supports interactive Western blot densitometry and immunofluorescence measurements, single-cell review, paired channels and reusable workflows. Inspect proposals against the original acquisition before accepting results. Manual review is required. In one lung tissue benchmark only 40 of 91 weakly labelled proSPC objects matched. Crowded cells and blot panels can produce both missed and duplicate detections. Research use only. Tissue-specific models are for non-commercial research only. See [validation](VALIDATION.md), [privacy](PRIVACY.md) and [credits](THIRD_PARTY.md). The release contains the compiled client and companion. No research images or personal profiles are bundled.

## 复核实现

本仓库提供 DSH 端源文件、编译后的客户端、Fiji 助手源码、模型权重和测试。下载使用请选发布页的预编译文件。开发者可按[构建及测试说明](BUILD.md)复现基础回归。项目未声明通用开源许可，第三方数据和模型按各自的许可使用。

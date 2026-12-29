# 研究数据与模型署名

本包不含公开研究原图、人工标注图或个人纠错库。以下工作将图像或标注转换为训练特征、数值权重或统计摘要。研究数据许可不涵盖其他作者的代码。原作者和数据托管方没有为本软件背书。

## 0.9.1 新增模型和实测来源

- **亮膜整细胞 FP-Membrane-1**。Can Shi、Jinghong Fan、Zhonghan Deng 等的 [CellBinDB 数据](https://doi.org/10.5281/zenodo.15370205)及[论文](https://doi.org/10.1093/gigascience/giaf069)。数据为 [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/)。使用 mIF 的 X98655X5 开发分组和合成对照，经亮度归一化、实例及边界转换、成像扰动和模拟点击，从头训练并转换成本机数值权重 `membrane-1.bin`、`membrane-check-1.bin`、`membrane-click-1.bin`。未使用 Z 组拟合权重，首次评估后调过定位尺度与噪声处理。
- **proSPC 局部复查与点选，仅限非商业研究**。使用 Melanie Dohmen、Mirja Mittermaier 和 Andreas Hocke（2024）的 [Human Lung Tissue Microscopy v1](https://doi.org/10.5281/zenodo.10669918)。将 L1 和 L3 两组配对 DAPI 与 proSPC，转换实例标注，对交叉预测候选做局部学习并模拟点击。新增 `prospc-focus-1.bin` 和 `prospc-click-1.bin` 按 [CC BY-NC 4.0](https://creativecommons.org/licenses/by-nc/4.0/) 提供，商业使用须联系相应权利人。其他组织模型沿用下文限制。
- **亮膜迁移核对**。Gaelle Letort、Arthur Michaut、Léo Valon、Nicolas Dray 等（2026）的 [EpiCure 上皮电影与校订标签](https://doi.org/10.5281/zenodo.20607705)，Natalie A. Dye 与 Marko Popovic（2026）的[果蝇翅盘上皮时间序列和校正边界](https://doi.org/10.5281/zenodo.22760592)，均为 [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/)。读取选定灰度通道和帧，后者按封闭边界生成近似实例。只发布统计。
- **其他图像核查**。Jun Ma 等（2024）的 [NeurIPS 2022 Cell Segmentation Competition Dataset](https://doi.org/10.5281/zenodo.10719375)，[CC BY-NC-ND 4.0](https://creativecommons.org/licenses/by-nc-nd/4.0/)。仅在非商业环境测试兼容性，不提供原图、处理图、标签或衍生模型。另用 LungMAP 的 [LMEX0000001611](https://www.lungmap.net/dataset/?dataset_id=LMEX0000001611) 与 [LMEX0000003693](https://www.lungmap.net/dataset/?dataset_id=LMEX0000003693) 核查 RGB 输入拦截。
- **WB**。Viswanath Das（2025）的 [SH-SY5Y 研究附图](https://doi.org/10.5281/zenodo.15235224) 与 Alicia Haydo、Jennifer Schmidt、Alisha Crider、Johanna Ertl 等（2024）的 [BRAT1 研究附图](https://doi.org/10.5281/zenodo.14390501)，均为 [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/)。以原尺寸图中的绿色分量核查候选位置与像素读数，报告汇总数据。读图参考位置由本项目另行粗读，原作者没有提供这些框或确认测量结果。

JAR 内另附 `lens/release-091-NOTICE.txt`。下文按开发阶段说明早期模型和测试，所提练习图、演示素材或早期练习包不随本次公开版发布。

## 预览 9 · 核与整细胞、点选模型

- FP-U2OS-1（u2os-1.bin）及点选模型 u2os-click-1.bin。将 Malou Arvidsson、Salma Kazemi Rashed 与 Sonja Aits（2022）提供的 [Hoechst 33342 核图及标注](https://doi.org/10.5281/zenodo.6657260)与 Salma Kazemi Rashed、Malou Arvidsson、Rafsan Ahmed、Sonja Aits（2024）的 [EGFP-Galectin-3 细胞图及标注](https://doi.org/10.5281/zenodo.12193890)按视野配对。两者均为 [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/)。使用 PNG 和颜色标签，重建实例、核支持和边界，加入成像增强和模拟点，独立训练与转换两套本机模型。没有移植作者神经网络。单独的 Windows 练习从同批测试图中选取 2 个视野，将核与细胞的灰度平面合为双通道 TIFF，实例转为整数标签，用于交互式对照。
- FP-Scales-1（scales-1.bin）、点选模型 scales-click-1.bin 和分合优先顺序参数。使用 Amirreza Mahbod 等（2021）的[论文](https://doi.org/10.3390/diagnostics11060967)和 [BitDepth_NucSeg 作者仓库快照](https://github.com/masih4/BitDepth_NucSeg/tree/e235d31d09779cf2adf075254ce337157bbffc6a)。仓库提供 [Apache 2.0 许可文件](https://github.com/masih4/BitDepth_NucSeg/blob/e235d31d09779cf2adf075254ce337157bbffc6a/LICENSE)。本包未复制其中的程序或模型。使用匹配的 8、16 位 DAPI 平面与作者的去重叠编号图。生成本项目的目标量、图像增强、模拟点击与局部特征，训练并转换为本机模型。原始核 ROI 用于辅助复算。单独的 Windows 练习选取 2 个 16 位平面另存为 ImageJ TIFF，并对作者修正标签编码以便离线对照，附数据仓库的许可文件。文件夹物种说明与论文有差异，按器官、倍率、位深和文件主名分组，不作物种或跨个体推断。
- 上述模型通过修改图像输入和监督信号得到，不代表原作者的结果。另用下述肺组织 HLT 数据核对原始 32 位数值、分割、双通道分类与相关系数，涉及该数据的内容仍限非商业研究。HLT 的旧例图为派生的 16 位副本，保留单独的数值口径。

## 预览 7 和 8 的模型、验证和练习

- FP-proSPC-2（prospc-2.bin 和 prospc-quality-2.bin）沿用下方的 [Human Lung Tissue Microscopy v1](https://doi.org/10.5281/zenodo.10669918)。开发者按标记拆分标注，使用 L1 与 L3 的配准双通道训练五个定位量和按交叉预测拟合的候选排序，并在 L4 选择参数。由 Melanie Dohmen、Mirja Mittermaier 和 Andreas Hocke（2024）的公开资料衍生。模型与单独的练习资料均按 [CC BY-NC 4.0](https://creativecommons.org/licenses/by-nc/4.0/) 限非商业研究。没有随包提供研究者个人反馈。
- 以下 WB 材料按 [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) 署名。仅用于读图、定位与灰度复算，研究图像不在 DSH 安装压缩包内。单独的 Windows 练习包包含部分转换到 TIFF 的工作平面和本项目生成的对照表。
- Erin K. Zess、Sophien Kamoun 的[公开图版和测量表](https://doi.org/10.5281/zenodo.2557821)用于斜排。图 1 取嵌入图像，三通道平均四舍五入。练习文件 slope.tif 保留原图版的图中文字。
- Nemanja Vukašinović 的[未处理膜图](https://doi.org/10.5281/zenodo.14748834)用于外框、弱带和多排检查。panel-10.tif 是图 5D 的灰度平面之一。
- Brian Do 的[膜图](https://doi.org/10.5281/zenodo.11117390)与 Yubao Cheng 等的[未裁剪补充图](https://doi.org/10.5281/zenodo.19959235)用于整膜回放。do_45.tif、do_57.tif 取自前者，嵌入图像 RGB 均值四舍五入。
- Martin Hennenberg 的[公开研究材料](https://doi.org/10.5281/zenodo.18338155)用于灰度对照。采用 Western blots.zip、作者灰度表及[论文方法](https://doi.org/10.1371/journal.pone.0345306)。sides.tif 只保留一张多带图的 596 × 319 像素子区，取三通道相同的灰度值，未保存原始文件名、临床信息或样本代号。框坐标随裁剪平移。表中序号是演示用的泳道位置。

## 预览 6 的 DAPI 组织核

- FP-Mosaic-1、FP-Mosaic-Order-1 和核中心复核分合排序使用 Parmida Ghahremani 等人的 [DeepLIIF](https://doi.org/10.5281/zenodo.4751737) 图块。[论文](https://doi.org/10.1038/s42256-022-00471-x)描述了原始项目。[CC BY 4.0](https://creativecommons.org/licenses/by/4.0/)。
- 取 DAPI 灰度和标注图的红蓝区域，按采集位置分组、缩放亮度、生成距离场、边缘和中心目标，训练新网络及复核排序。用交叉预测训练排序，折叠数值权重用于本地 CPU。没有使用原论文权重。随附离线练习另从开发组抽取三对灰度图并重组为 TIFF。使用情况不代表原作者支持或临床认可。

## 预览 5 的 WB 验证材料

- JVD Molino、JCM de Carvalho、SP Mayfield（2017）的[图像与计算表](https://doi.org/10.5281/zenodo.1118978)用于测量曲线与排序核对。读取 8 位图像，仅比较表格中保存的数值。两组样本顺序按图像位置推定。
- Lucie Bracq（2025）的[归档图像](https://doi.org/10.5281/zenodo.15834887)中 Fig. 5J 用于检查印刷框线。读取 RGB 的第一通道，比较去除框线峰顶建议前后的结果，未改动原始测量值。
- 两项均采用 [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/)。报告为本项目重新计算的汇总。原图及原表不在 DSH 包中。

## 模型和参考数据

- 培养细胞分割模型、点选生成与复核模型、单细胞复核、接触边界与分合方向的排序模型、预览 5 依据提示模型使用 Trina De、Adrian Urbanski、Subasini Thangamani、Maria Wyrzykowska 和 Artur Yakimovich 的 [HeLaCytoNuc](https://doi.org/10.14278/rodare.3001)（2024，[CC BY 4.0](https://creativecommons.org/licenses/by/4.0/)）。对图像通道归一化，转换细胞标签，利用标注模拟正负点，拟合前景、实例和排序特征。部分参考标签由软件生成。
- **非商业研究专用**的组织模型 FP-proSPC-2、FP-proSPC-1、FP-Tissue-Box-1、FP-Tissue-2、FP-Irregular-1、弱标记补查、组织点选生成与复核模型及组织复核排序使用 Melanie Dohmen、Mirja Mittermaier 和 Andreas Hocke 的 [Human Lung Tissue Microscopy v1](https://doi.org/10.5281/zenodo.10669918)（2024）。对双通道图像及轮廓标注做缩放、归一化、模拟点选和特征提取，训练了新参数。组织模型权重按 [CC BY-NC 4.0](https://creativecommons.org/licenses/by-nc/4.0/) 提供。仅在 Fiji 主动选择相关模式或加载含该设置的流程时使用。如需商业使用，请向相应权利人取得许可。
- 细胞前景与弱边模型使用 Salma Kazemi Rashed、Malou Arvidsson、Rafsan Ahmed 和 Sonja Aits 的 [Aitslab_bioimaging2 v1](https://doi.org/10.5281/zenodo.12193890)，按 [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) 使用。提取前景与边缘统计、增强并拟合参数。
- 核区和密集核使用 Florian Kromp 等人的 [S-BIAD634](https://www.ebi.ac.uk/biostudies/bioimages/studies/S-BIAD634) 与 Caicedo 等人的 [BBBC039v1](https://bbbc.broadinstitute.org/BBBC039)，均为 CC0。感谢 [Broad Bioimage Benchmark Collection](https://doi.org/10.1038/nmeth.2083)。提取灰度和轮廓特征，训练前景与分离模型。

- 预览版的 FP-Compact-1 与 FP-Compact-Order-1 使用上述 BBBC039 和 Kromp 训练视野。归一化、训练核前景、中心及偏移特征，另拟合候选核的复核顺序。详情见 JAR 中 lens/compact-nuclei-NOTICE.txt。
- 仅用于人工参照测试的原图来自 [Olivia Aguado 等](https://doi.org/10.5281/zenodo.22107836)、[Jana Brunner 等](https://doi.org/10.5281/zenodo.20787133) 和 [Ryuta Asada、Ben Montpetit](https://doi.org/10.5281/zenodo.8336748)，均为 [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/)。这些图和标注未打入插件。

- FP-proSPC-1 的候选与排序，以及 FP-Tissue-Box-1 的单个粗框辅助，使用上述 Human Lung Tissue Microscopy 的 L1、L3 图像、变换后的注释和模拟框训练。新增权重按 [CC BY-NC 4.0](https://creativecommons.org/licenses/by-nc/4.0/) 提供。
- FP-Section-1 的训练使用 Can Shi、Jinghong Fan、Zhonghan Deng 等的 [CellBinDB](https://doi.org/10.5281/zenodo.15370205) 的 160 张 ssDNA 核染色图、变换的实例轮廓以及原小核训练数据。训练核模型、复核排序与分合比较。来源为 [CC0](https://creativecommons.org/publicdomain/zero/1.0/)，另见[论文](https://doi.org/10.1093/gigascience/giaf069)。模型清单见 JAR 中 lens/preview-2-NOTICE.txt。
- 追加验证数据来自 Abishek Sankaranarayanan、Georgii Khachaturov、Kimberly S. Smythe、Shachi Mittal 的[核分割评测](https://doi.org/10.5281/zenodo.13306714)和 Devin Clegg 的 [Western blot raw data](https://doi.org/10.5281/zenodo.22092552)，均为 [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/)。分别裁切核视野、抽取灰度通道并重新测量，仅作评估。原图不在插件内。

- 预览 3 使用 [Loft 等的 WB 原图和配套说明](https://doi.org/10.5281/zenodo.5810203)核对排框、上样位置和灰度读数。预览 4 使用 [Odetta Antico 等的 WB 原图](https://doi.org/10.5281/zenodo.5163706)制作道距对照、划分原始位置并复算，用 [Parmida Ghahremani 等的 DeepLIIF 图块](https://doi.org/10.5281/zenodo.4751737)抽取 DAPI 和标记图，转换参考色块并复核。三个公开来源标为 [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/)。这些测试图和相应原始数据不在 DSH 安装包内。

## 运行环境

Fiji、ImageJ、Java、DeepSeek Harness 由使用者另行安装。本包只包含像析的插件代码、编译后的前端、助手 JAR 及相关说明。前端运行时由 DSH 提供。

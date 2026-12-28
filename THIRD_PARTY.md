# 研究数据与模型署名

本包不含公开研究原图、人工标注图或个人纠错库。以下工作将图像或标注转换为训练特征、数值权重或统计摘要。研究数据许可不涵盖其他作者的代码。原作者和数据托管方没有为本软件背书。

## 模型和参考数据

- 培养细胞分割模型、点选生成与复核模型、单细胞复核、接触边界与分合方向的排序模型使用 Trina De、Adrian Urbanski、Subasini Thangamani、Maria Wyrzykowska 和 Artur Yakimovich 的 [HeLaCytoNuc](https://doi.org/10.14278/rodare.3001)（2024，[CC BY 4.0](https://creativecommons.org/licenses/by/4.0/)）。对图像通道归一化，转换细胞标签，利用标注模拟正负点，拟合前景、实例和排序特征。部分参考标签由软件生成。
- **非商业研究专用**的组织模型 FP-Tissue-2、FP-Irregular-1、弱标记补查、组织点选生成与复核模型及组织复核排序使用 Melanie Dohmen、Mirja Mittermaier 和 Andreas Hocke 的 [Human Lung Tissue Microscopy v1](https://doi.org/10.5281/zenodo.10669918)（2024）。对双通道图像及轮廓标注做缩放、归一化、模拟点选和特征提取，训练了新参数。组织模型权重按 [CC BY-NC 4.0](https://creativecommons.org/licenses/by-nc/4.0/) 提供。仅在 Fiji 主动选择相关模式或加载含该设置的流程时使用。如需商业使用，请向相应权利人取得许可。
- 细胞前景与弱边模型使用 Salma Kazemi Rashed、Malou Arvidsson、Rafsan Ahmed 和 Sonja Aits 的 [Aitslab_bioimaging2 v1](https://doi.org/10.5281/zenodo.12193890)，按 [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) 使用。提取前景与边缘统计、增强并拟合参数。
- 核区和密集核使用 Florian Kromp 等人的 [S-BIAD634](https://www.ebi.ac.uk/biostudies/bioimages/studies/S-BIAD634) 与 Caicedo 等人的 [BBBC039v1](https://bbbc.broadinstitute.org/BBBC039)，均为 CC0。感谢 [Broad Bioimage Benchmark Collection](https://doi.org/10.1038/nmeth.2083)。提取灰度和轮廓特征，训练前景与分离模型。

## 运行环境

Fiji、ImageJ、Java、DeepSeek Harness 由使用者另行安装。本包只包含像析的插件代码、编译后的前端、助手 JAR 及相关说明。前端运行时由 DSH 提供。

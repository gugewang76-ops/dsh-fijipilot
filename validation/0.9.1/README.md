# 0.9.1 汇总复核

[验证说明与实测局限](../../VALIDATION.md) · [数据来源与许可](../../THIRD_PARTY.md)

以下只提供按视野汇总的计数，用于检查分母、弱组覆盖与图间差异。可直接用电子表格打开 CSV，或在仓库根目录执行下列命令。使用 Python 3.9 或更新版本的标准库，无需网络。脚本不运行模型，不重建研究图像或提供原始标注。

```sh
python3 validation/0.9.1/summarize.py
```

- [instances.csv](instances.csv) 中每个视野和算法一行。`HLT_held` 和 `HLT_oldTest` 是两组曾评估的肺组织图，`CellBinDB` 是 Z 组，`EpiCure` 与 `Wing` 是两套上皮影像。`model` 为对应的 proSPC 2 或亮膜模型的初始结果。`otsu56`、`otsu14` 对应 Otsu 加分水岭的两种面积下限。用 `2 × sum(tp) / (sum(gt) + sum(pred))` 复算实例 F1。`gt` 指参考数，`pred` 指预测数，`tp` 指 IoU 严格大于 0.5 的匹配数。`nweak`、`nrough` 分别为相对弱组和不规则组参考数，`weak`、`rough` 为其中的匹配数。`glued`、`split` 只记录粘连、过拆筛查线索。不要把不同算法的参考数相加。
- [point.csv](point.csv) 分别列出旧预览版 `preview9`、早期亮膜方案 `dev` 与当前候选 `current`。`center` 是参考中心附近，`internal` 为标注内的随机点，`background` 是邻近背景。`trials` 为试画次数，`drafts` 为生成草稿次数，`matched` 为匹配目标的草稿数。背景行没有目标，只检查误出稿。中心与内部点来自同一组参考，不能当作独立样本，更不能将这些匹配数计入全自动结果。
- [blot.csv](blot.csv) 使用粗读位置核查。Das 的开发组 `dev` 与其余 `hold`，Haydo 的 `brat` 各自独立统计。`scan` 包括整膜备查行，`top10` 在每张图上走过前 10 处以内提示，`all` 尝试每一处允许确认的提示。`clear_ref`、`weak_ref`、`blank_ref`、`unscored` 为清晰、较弱、空白与不参与评分的位置数。`clear`、`weak`、`blank` 为覆盖的相应位置数。`boxes` 为最终框数。`clues` 表示该阶段查看的提示数，其中 `blocked`、`changed`、`added` 分别为受保护、替换和新增。逐项模拟确认用于估计复查负担，不建议全部接受。
- 数据集的切分、开发前后顺序与光学条件见验证说明。时间序列中同一次采集的帧可能高度相关。相邻视野也可能共享组织来源。表中的字段名来自公开资料或测试编号。未附实验图、轮廓、原始测量文件、个人路径或用户反馈。

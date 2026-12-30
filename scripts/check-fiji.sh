#!/usr/bin/env bash
# Usage: IJ_JAR=/path/to/ij-1.54p.jar bash scripts/check-fiji.sh [--desktop]
set -euo pipefail
umask 077
cd "$(dirname "$0")/.."
: "${IJ_JAR:?Use a local ImageJ 1.54p jar}"
ij=$(realpath "$IJ_JAR")
home=$(mktemp -d "${TMPDIR:-/tmp}/fijipilot-check.XXXXXXXX")
echo "Scratch directory $home"
export HOME="$home"
src="$PWD/fiji"
if [[ ! -d "$src" ]];then src="$PWD/../fiji";fi
jar="$PWD/companion/FijiPilot_Assistant.jar"
mkdir "$home/classes" "$home/plugins"
cp "$jar" "$home/plugins/"
classpath="$ij:$jar:$home/classes"
javac -encoding UTF-8 --release 8 -proc:none -cp "$classpath" -d "$home/classes" "$src"/test/lens/*.java "$src"/test/Discovery.java
for t in EngineTest HorizontalBandsTest SignalRangeTest MeasurementGuardTest SourceDriftTest StoreTest PairTest FloatPairTest WorkflowTest SuggestTest GuidedTest BrightNetTest CorrectionTest CorrectionGuardTest NuclearNetTest AutoReviewTest ExperimentTest SeedCellsTest ShoreCellsTest CompactNucleiTest MosaicNucleiTest FieldEdgesTest MosaicPairsTest SectionNucleiTest NuclearPairsTest FloatNucleiTest FloatCellsTest ScaleCellsTest ScalePromptTest MembraneTest CellContactsTest ScaleViewTest ScaleContactTest BoxContourTest ExactPlanesTest InstanceLearnerTest BoundaryTest CellReviewTest PointContourTest ContourBrushTest PointSplitTest CellAuditTest LabelComparisonTest FieldSurveyTest ObjectChecksTest MethodTrialTest ReviewQueueTest FeedbackTransferTest GroupReviewTest VisitPreferenceTest LimitedEvidenceTest PrecisionSafetyTest PriorityTest IrregularCellsTest WeakGuardTest WholeBlotGridTest WholeBlotTrackTest ScannerTest BlotDirectionTest BlotLeadTest BlotFixTest WholeBlotContextTest WholeBlotLearningTest DenseTest WholeCellTest WholeBlotTest SplitTest BlotProfileTest BlotAuditTest BlotFrameTest BlotMarginTest BlotNearbyTest BlotAnnotationTest BlotEvidenceTest BlotReferenceTest BlotShiftTest BlotPixelsTest BlotWideTest BlotColorTest BlotLevelsTest BlotLanesTest LaneSpacingTest LanePeaksTest PeakInterpolationTest PeakStabilityTest BlotTargetTest BlotBalanceTest BoxFringeTest WorkflowReplayTest DemoRules; do
 timeout 100 java -Djava.awt.headless=true -Duser.home="$home" -cp "$classpath" "lens.$t" "$home"
done
if [[ ${1:-} == --desktop ]];then
 (cd "$home";timeout 40 xvfb-run -a java -Duser.home="$home" -cp "$ij:$home/classes" Discovery "$home")
 for t in BlueDesktopTest DesktopTest BatchTest TeacherTest PilotTest VisionDesktopTest ReferenceDesktopTest ReviewDesktopTest PointDesktopTest BrushDesktopTest CompareDesktopTest SurveyDesktopTest MethodDesktopTest CompactDesktopTest ScaleDesktopTest MembraneDesktopTest SectionDesktopTest EdgeDesktopTest ExactDesktopTest WholeBlotDesktopTest BlotNearbyDesktopTest SmallBlotDesktopTest BlotLanesDesktopTest LaneGapDesktopTest PeakDesktopTest InterpolationDesktopTest BlotBalanceDesktopTest BlotLeadDesktopTest BlotFixDesktopTest PairDesktopTest ExperimentDesktopTest BoundaryDesktopTest LedgerDesktopTest FlowBatchTest; do
  timeout 120 xvfb-run -a -s '-screen 0 1320x960x24' java -Dawt.useSystemAAFontSettings=on -Dswing.aatext=true -Duser.home="$home" -cp "$classpath" "lens.$t" "$home"
 done
fi

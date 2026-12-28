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
for t in EngineTest MeasurementGuardTest SourceDriftTest StoreTest PairTest WorkflowTest SuggestTest GuidedTest BrightNetTest CorrectionTest CorrectionGuardTest NuclearNetTest AutoReviewTest ExperimentTest SeedCellsTest InstanceLearnerTest BoundaryTest CellReviewTest PointContourTest PointSplitTest CellAuditTest LabelComparisonTest FieldSurveyTest ObjectChecksTest MethodTrialTest ReviewQueueTest FeedbackTransferTest GroupReviewTest PrecisionSafetyTest PriorityTest IrregularCellsTest WeakGuardTest WholeBlotGridTest WholeBlotTrackTest ScannerTest BlotDirectionTest BlotLeadTest WholeBlotContextTest WholeBlotLearningTest DenseTest WholeCellTest WholeBlotTest SplitTest BlotProfileTest BlotAuditTest BlotFrameTest BlotAnnotationTest BlotEvidenceTest BlotReferenceTest WorkflowReplayTest DemoRules; do
 timeout 100 java -Djava.awt.headless=true -Duser.home="$home" -cp "$classpath" "lens.$t" "$home"
done
if [[ ${1:-} == --desktop ]];then
 (cd "$home";timeout 40 xvfb-run -a java -Duser.home="$home" -cp "$ij:$home/classes" Discovery "$home")
 for t in DesktopTest BatchTest TeacherTest PilotTest VisionDesktopTest ReferenceDesktopTest ReviewDesktopTest PointDesktopTest CompareDesktopTest SurveyDesktopTest MethodDesktopTest WholeBlotDesktopTest BlotLeadDesktopTest PairDesktopTest ExperimentDesktopTest BoundaryDesktopTest FlowBatchTest; do
  timeout 120 xvfb-run -a -s '-screen 0 1320x960x24' java -Duser.home="$home" -cp "$classpath" "lens.$t" "$home"
 done
fi

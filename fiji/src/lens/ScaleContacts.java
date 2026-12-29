package lens;

import ij.process.ImageProcessor;
import java.util.*;
import static lens.Segments.check;

/** Clicks derived from the two candidate masks are independent positive
 * probes. A disagreement never supplies new foreground. An internal line
 * must be drawn or prompted by the user even after viewing a disagreement. */
final class ScaleContacts {
    private static final int BUDGET=96;
    private static final int[] SHAPE={4,8,10,11,13,14,19,20,31,32};
    private static final int[] PROMPT={2,4,5,6,12,13,14,16,18,20,26};
    // Native 16-bit development views only. Fixed coefficients per task,
    // never adjusted by labels from the image currently being analysed.
    private static final double[][] MERGE={
        {0.8430249172313,0.6000272158448,0.6362259754243,1.03264053655,6.047812090575,6.587286035523,5.831048372138,0.6603115508973,1.145050994312,0.9492756742557,0.9809360642471,0.5422097411093,0.7643695762523,0.9779413519925,0.2254902481105,0.4212824422503,0.8967974906262,0.5057991355537,0.5041591624902,0.9068758872459,0.8869642610188},
        {0.0836612767083,0.2495692482661,0.2447712378663,0.2996473657145,0.5925388956082,0.6915489585326,0.7346498803236,0.2216637124793,0.1476547287584,0.135742488903,0.03208010751726,0.3843148902264,0.3078364575575,0.03679527475029,0.2223607873054,0.2745900019142,0.05746022056621,0.2812298089962,0.2804084723573,0.04975673057441,0.1037021673194},
        {1.010275471237,-0.0276580134666,-0.1318540131044,-0.1421496483738,-0.2264873708083,0.3309857632179,0.1117526090624,0.2108828261282,0.05673488686606,0.2803833096777,-0.1942650632213,-0.07865288391622,0.07908227519467,0.1976664298918,-0.0910047966407,-0.2233170181905,-0.1038393172163,-0.02445832928014,0.07494701803139,0.08205858602973,0.04600149045818,-0.03108171339638},
        {-0.0003884031147723,0.4139457253045,-0.004129927207093,-0.1601935328218,-0.1714676901191,0.09338700423556,0.01793296633923,-0.01518536413271,0.1365999224101,0.07364733583156,0.01918764029607,-0.1995800216952,0.1706729076558,0.2908795020753,-0.06959622168542,-0.2011614752447,-0.1171525942843,-0.1073478300018,0.08818647722127,0.09639262461855,-0.1254237865491,0.2167071220528},
        {-0.598121110527,-0.1191023359976,0.1564000613835,0.1677098172378,0.2352068410763,-0.254745247056,-0.03513995126282,-0.06575477816479,-0.04922962465057,-0.1031566059462,0.2145512798145,0.1812104917521,-0.2471096051613,-0.2456233925428,0.1800070728108,0.2541488295432,0.1867207345833,0.006668665548761,-0.1621611882455,-0.1733833442878,0.01029003918365,0.05541541266615}
    };
    private static final double[][] SPLIT={
        {0.8564722569062,0.574426563881,0.5802740785923,0.8463084349358,6.130789057168,6.342721328772,5.401872795061,0.5721401721275,1.139704886551,0.9766026196793,0.9777327389039,0.8389092581023,0.9605205147653,0.9771861954085,0.05649300376851,0.208655480786,0.9033549137311,0.7230705340817,0.7206557870245,0.9173918916769,0.8090367064493},
        {0.09239636823477,0.2359916995283,0.2353619013168,0.3065270550691,0.5763077260412,0.7284652888356,0.5727481677536,0.2296748270121,0.1243949847293,0.1070530247836,0.04600564916165,0.2364529004077,0.07027244862597,0.04308889698188,0.08191778754758,0.1839246119124,0.06640772822331,0.1936293618441,0.1933949104569,0.04879099188338,0.1641264564715},
        {-0.991950564354,-0.4915175444655,0.1579995489356,0.1781278056637,-0.4170522713839,-0.09190403526362,-0.3339035562199,-0.009133734980166,-0.3248247749571,0.0500830889364,-0.2561145843076,-0.0211031575488,-0.0613222413414,-0.3049589124883,-0.1831578826216,-0.01904029016429,0.03657612673554,-0.07164049049318,0.07374258701849,0.069212424585,-0.05921639132779,-0.1061117925923},
        {-2.649222707878,0.3209417273849,0.1447901053964,0.1106640083307,0.07559692996704,-0.2661992132662,-0.1509598046076,-0.02461210081777,-0.1486131016767,0.245449495361,0.1807053344622,0.1016313127746,-0.04915145487163,0.1941932805868,0.1440090702703,0.1275550577558,0.1754408447748,0.02636480746192,-0.1542560195456,-0.1582921364981,0.0440467796147,0.09699920563495},
        {0.6945893517667,0.4121280010649,-0.165842304352,-0.1513014162141,0.3009690694605,0.1980820055524,0.370949691285,-0.0114766971027,0.3570402421246,-0.1248699035434,0.1079209197081,0.03753478196466,0.1144738579365,0.2283542347407,0.1581889294824,0.07879270268853,-0.1104474576166,0.0296974868682,-0.01997377621606,-0.01399314017164,-0.04219643513491,0.09362373085104}
    };
    static boolean active(Analysis a){return ScalePrompt.supported(a)&&a.cellPlan.compact;}
    static boolean available(Analysis a){
        if(!active(a))return false;
        int w=a.gray.getWidth(),h=a.gray.getHeight();
        return ScaleView.fits(w,h,false,67)&&ScaleView.fits(w,h,false,150);
    }
    static double rank(boolean split,double[] info,double[] probes){
        check(info.length==NuclearPairs.DIM&&probes.length==28,"缺少核边界或点选特征");
        double[][] m=split?SPLIT:MERGE;
        double[] z={m[2][0],m[3][0],m[4][0]};
        for(int i=0;i<SHAPE.length+PROMPT.length;i++){
            double v=i<SHAPE.length?info[SHAPE[i]]:probes[PROMPT[i-SHAPE.length]];
            check(Double.isFinite(v),"核分歧特征异常");
            double a=Math.max(-3.,Math.min(3.,(v-m[0][i])/m[1][i]));
            for(int j=0;j<3;j++)z[j]+=a*m[j+2][i+1];
        }
        for(int j=0;j<3;j++)z[j]=1./(1.+Math.exp(-z[j]));
        return .45*z[0]+.40*z[1]+.15*(1.-z[2]);
    }
    static List<BoundaryAdvisor.Hint> review(Analysis a,InstanceLearner bank,ImageProcessor nuclei,int[] ids,BitSet locked){
        check(available(a),"尺度复核要求「多尺度组织核」仅核范围，短边至少 95 像素，放大后不得超过 8388608 像素");
        ReviewProfile.Field field=new ReviewProfile.Field(a,ids);
        ArrayList<BoundaryAdvisor.Hint> out=new ArrayList<>();
        BitSet used=(BitSet)locked.clone();
        PromptContact evidence=new PromptContact(new ScalePrompt(a));
        for(int scale:new int[]{67,150}){
            Segments.interrupted();
            ScaleView view=new ScaleView(a,scale);
            NuclearPairs scan=new NuclearPairs(nuclei,ids,view.projected,locked,false,true,scale);
            List<NuclearPairs.Case> cases=scan.evaluate();
            // Bound latency on very dense fields. Prefer overlaps covering
            // both sides over tiny peripheral shifts for the same location.
            if(cases.size()>BUDGET)cases.sort(Comparator.<NuclearPairs.Case>comparingDouble(v->-v.stats[4])
                .thenComparingInt(v->v.hint.y).thenComparingInt(v->v.hint.x));
            int seen=0;
            for(NuclearPairs.Case v:cases){
                Segments.interrupted();
                if(++seen>BUDGET)break;
                BoundaryAdvisor.Hint q=v.hint;
                if(q.split&&Math.min(q.first.length,q.second.length)<a.cellPlan.min)continue;
                double[] l=evidence.features(q);if(l==null)continue;
                double base=rank(q.split,v.stats,l);
                if(base<(q.split?.45:.60))continue;
                check(q.stillFits(a.result),"原始分割已变化，请重新核对");
                q.contrast=q.orderOnly=q.limitedEvidence=q.guardAvailable=true;
                q.cue=field.describe(q);q.visual=base;
                bank.reviews.assess(q,new double[]{1,1,1},false);
                // A repeated rejection also hides near duplicates that use
                // the same current object. It never removes any foreground.
                if(q.veto){used.set(q.a);if(!q.split)used.set(q.b);continue;}
                q.selection=base;q.order=base+.40*Math.max(-.20,Math.min(.20,q.feedback));
                // Experience can change rank, never unlock an unconvincing direction.
                q.deferred=q.split||base<.70||!q.repeat&&q.order<.70;
                String vote=q.repeat?" · 曾核定同特征":q.feedback<0?" · 相似位置曾拒绝":q.feedback>0?" · 采纳经验参与排序":"";
                q.prompt=(q.deferred?"备查":"优先")+" · 核尺度分歧"+vote;
                out.add(q);
            }
        }
        return NuclearPairs.unique(out,used);
    }
}

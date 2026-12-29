package lens;

/** Triage only. This score is never used for foreground, thresholds, inclusion
 * or count. Separate from the ordered, user-specific adjustments in ObjectVotes. */
final class ScaleOrder {
    private ScaleOrder(){}
    // Grouped by field, one set of coefficients for both native bit depths.
    private static final double[] CENTER={0.8980261193,0.6863684926,0.4792316662,0.4097948144,0.1394460363,0.7492636615,0.6905320754,0.0689339888,25.43537289,0.9665655351,-0.3348192599};
    private static final double[] SD={0.04646201897,0.131725938,0.1823765824,0.03537406435,0.3464113729,0.1993601801,0.09903485768,0.1425111349,5.45639262,0.6424759214,1.111269682};
    private static final double[] WEIGHT={-1.986120197,-0.5195696598,-0.5773140468,-0.2264849407,0.1210955881,-0.1996702989,-0.1664525916,-0.1189081303,0.6042393686,0.1007683994,-0.4505580208,0.2504050423};
    static boolean active(String method){
        return MembraneCells.NAME.equals(method)||ScaleCells.U2OS.equals(method)||ScaleCells.SCALES.equals(method);
    }
    static boolean grouped(String method){return active(method)||ShoreCells.NAME.equals(method);}
    static boolean grouped(Analysis a){
        return a!=null&&a.cellOutput!=null&&grouped(a.cellOutput.summary.get("seedAlgorithm"));
    }
    static double risk(ScaleRegions.Part p){
        double size=Math.log(p.size/370.);
        double[] x={p.support,p.peak,p.shade,p.radial,p.clipped?1:0,p.aspect(),p.box(),
            p.adjacent/(double)p.perimeter,Math.min(90.,p.shape()),Math.abs(size),size};
        double y=WEIGHT[0];
        for(int j=0;j<x.length;j++)y+=WEIGHT[j+1]*Math.max(-3.,Math.min(3.,(x[j]-CENTER[j])/SD[j]));
        return 1./(1.+Math.exp(-y));
    }
    static double attention(ScaleRegions.Part p,boolean paired,double evidence){
        // The review list has a common 0.30 first-look tier. Do not fit the
        // nuclear ordering rule on sparse whole-cell disagreement examples.
        return Math.min(.99,paired?1.50*(1.-evidence):1.20*risk(p));
    }
}

package lens;

import java.util.Map;
import static lens.Engine.put;

/** Descriptive intensities only. A measured zero, a constant plane, and no
 * measurement must stay distinct even for a negative control or signed float. */
final class SignalRange {
    static final String PREFIX="测量像素 · ";
    static String state(int n,double low,double high,int zero){
        if(n==0)return "";
        if(zero==n)return "all_zero";
        if(n==1)return "single_pixel";
        return low==high?"constant":"varied";
    }
    static String caution(int n,double low,double high,int zero){
        if(n==0)return "";
        if(zero==n)return "分析区内原始读数全为 0，已保留实测零值。请核对当前平面、通道、导出范围和阴性对照。";
        if(n==1)return "分析区只有一个像素，无法判断区域内变化。";
        if(low==high)return "分析区内所有像素读数相同。请核对原图和选区，不宜由此判定信号分布。";
        return "";
    }
    static void describe(Map<String,String> row,int n,double min,double max,int zeros,int limit,boolean integer){
        row.put("signalState",state(n,min,max,zeros));
        put(row,"signalMin",min);put(row,"signalMax",max);
        put(row,"zeroPixels",zeros);put(row,"ceilingPixels",integer?limit:Double.NaN);
    }
    static final class Totals {
        int zero,flat,clipped;
        void add(int n,double min,double max,int zeros,int limit){
            if(zeros==n)zero++;
            else if(n>1&&min==max)flat++;
            if(limit>0)clipped++;
        }
        void describe(Result r,boolean integer,boolean paired){
            Map<String,String> m=r.summary;
            put(m,paired?"pairZeroObjectsB":"zeroObjects",zero);
            put(m,paired?"pairFlatObjectsB":"flatObjects",flat);
            put(m,paired?"pairCeilingObjectsB":"ceilingObjects",integer?clipped:Double.NaN);
        }
    }
}

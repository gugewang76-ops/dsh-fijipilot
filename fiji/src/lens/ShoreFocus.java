package lens;

import java.io.*;
import java.util.*;
import static lens.Segments.check;

/** A proposed footprint is an input, not a training label. All evidence is
 * computed on native, paired samples of the current field alone. */
final class ShoreFocus {
    private static MosaicMap.Model model;
    private static synchronized MosaicMap.Model model(){
        try{
            if(model==null)model=new MosaicMap.Model(ShoreFocus.class.getResourceAsStream("/lens/prospc-focus-1.bin"),0x46505231);
            return model;
        }catch(IOException ex){throw new IllegalArgumentException("proSPC 局部复查权重缺失或损坏，请核对配套 JAR",ex);}
    }
    static double[] inspect(ShoreMap m,int[] pixels){
        int w=m.w,h=m.h,x0=w,y0=h,x1=0,y1=0;
        for(int p:pixels){
            int x=p%w,y=p/w;
            x0=Math.min(x0,x);x1=Math.max(x1,x);
            y0=Math.min(y0,y);y1=Math.max(y1,y);
        }
        if(x1-x0>=120||y1-y0>=120)return null;
        int left=(x0+x1+1)/2-64,top=(y0+y1+1)/2-64;
        float[] in=new float[16*64*64];
        for(int y=Math.max(0,top);y<Math.min(top+128,h);y++)for(int x=Math.max(0,left);x<Math.min(left+128,w);x++){
            int j=y*w+x,u=x-left,v=y-top,b=16*(v/2*64+u/2)+2*(v&1)+(u&1);
            in[b]=m.nuclear.v[j];in[b+4]=m.stain.v[j];in[b+8]=m.at(0,j);
        }
        for(int p:pixels){
            int u=p%w-left,v=p/w-top;
            in[16*(v/2*64+u/2)+2*(v&1)+(u&1)+12]=1;
        }
        float[] logits=model().forward(in,64,64);
        double[] q=new double[4];
        for(int p:pixels){
            int u=p%w-left,v=p/w-top,b=4*(v/2*64+u/2);
            for(int k=0;k<4;k++){
                check(Float.isFinite(logits[b+k]),"proSPC 复查数值异常");
                q[k]+=1./(1.+Math.exp(-logits[b+k]));
            }
        }
        for(int k=0;k<4;k++)q[k]/=pixels.length;
        return q;
    }
    // A reordering cannot create a count, shrink a mask or allocate another
    // early slot. Large fields keep all unexamined candidates in their places.
    static final int LIMIT=48;
    static int reorder(ShoreMap m,List<CellCheck> list,Map<String,String> fields){
        ArrayList<Integer> ids=new ArrayList<>();
        for(int i=0;i<list.size();i++)if(list.get(i).id==0)ids.add(i);
        ids.sort((a,b)->Double.compare(list.get(b).rank,list.get(a).rank));
        int examined=0,moved=0;
        if(ids.size()>1){
            Map<Integer,Double> focus=new HashMap<>();
            for(int i:ids){
                if(examined>=LIMIT)break;
                Segments.interrupted();
                double[] q=inspect(m,list.get(i).missed);
                if(q!=null){focus.put(i,q[2]);examined++;}
            }
            ArrayList<Integer> prior=new ArrayList<>();
            for(int i:ids)if(focus.containsKey(i))prior.add(i);
            ArrayList<Integer> order=new ArrayList<>(prior);
            order.sort((a,b)->Double.compare(focus.get(b),focus.get(a)));
            for(int k=0;k<order.size();k++){
                int i=order.get(k);CellCheck c=list.get(i);
                double value=list.get(prior.get(k)).rank;
                if(value==c.rank)continue;
                list.set(i,new CellCheck(c,value));moved++;
            }
        }
        fields.put("proSpcLocalChecks",""+examined);
        fields.put("proSpcLocalMoves",""+moved);
        fields.put("proSpcReviewOrder","local-support-1");
        return moved;
    }
}

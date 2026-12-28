package lens;

import ij.ImagePlus;
import ij.gui.Roi;
import ij.process.ByteProcessor;
import java.util.Arrays;

/** Regression against an actual FPC1 fixture and large-area score inversions. */
public final class CorrectionGuardTest {
    private static final String V1="FPC1.RlBDAQAAAAEAAQAAgICAAAANzfvDjg";
    private static final String CONTINUED="FPC1.RlBDAQAAAAIAAgAAgICAAAANgICAAAANjYSNhA";
    private static void check(boolean good,String detail){if(!good)throw new AssertionError(detail);}
    private static void rejects(Runnable r){
        try{r.run();}catch(IllegalArgumentException ok){return;}
        throw new AssertionError("invalid input accepted");
    }
    public static void main(String[] args){
        ImagePlus gray=new ImagePlus("uniform",new ByteProcessor(128,128));
        float[] base=new float[128*128];
        Arrays.fill(base,.05f);
        CorrectionModel old=CorrectionModel.decode(V1);
        check(old.encode().equals(V1),"legacy payload changed");
        check(old.update(gray,base,new Roi(4,7,1,1),null).encode().equals(CONTINUED),"legacy training changed");
        float[] original=old.predict(gray,base,90);
        for(float value:original)check(value==.9525f,"legacy score changed");
        rejects(()->CorrectionModel.decode("FPC2."+V1.substring(5)));
        for(float p:new float[]{.05f,.10f,.49f,.5f,.88f,.91f,.99f}){
            Arrays.fill(base,p);
            for(boolean increase:new boolean[]{true,false}){
                Roi mark=new Roi(30,30,7,7);
                CorrectionModel m=new CorrectionModel().update(gray,base,increase?mark:null,increase?null:mark);
                check(m.encode().startsWith("FPC2."),"missing guarded format");
                rejects(()->CorrectionModel.decode("FPC1."+m.encode().substring(5)));
                rejects(()->m.predict(gray,base,0));
                rejects(()->m.predict(gray,base,100));
                for(int cutoff:new int[]{5,10,50,75,90,99}){
                    float[] guarded=m.predict(gray,base,cutoff);
                    check(Arrays.equals(guarded,CorrectionModel.decode(m.encode()).predict(gray,base,cutoff)),"replay");
                    if(cutoff==50)check(Arrays.equals(guarded,m.predict(gray,base)),"default threshold");
                    int flips=0;
                    for(int i=0;i<base.length;i++){
                        check(increase?guarded[i]>=p:guarded[i]<=p,"changed residual sign");
                        if((p>=cutoff/100f)!=(guarded[i]>=cutoff/100f))flips++;
                        check(base[i]==p,"mutated base");
                    }
                    check(flips<=base.length/8,"field-wide inversion");
                }
            }
        }
        System.out.println("CorrectionGuardTest: FPC1 replay and continuation, FPC2 bounded changes at six cutoffs OK");
    }
}

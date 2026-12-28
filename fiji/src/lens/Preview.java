package lens;
import ij.ImageJ;
import ij.IJ;
import javax.swing.SwingUtilities;

public final class Preview {
    static final String VERSION="0.9.0";
    public static void main(String[] args){
        if(args.length==1&&"--check".equals(args[0])){
            Params p=new Params();
            Analysis a=new Analysis(Samples.make(false,7),p,null);
            p.mode="WB";
            Analysis b=new Analysis(Samples.make(true,7),p,null);
            if(!"72".equals(a.result.summary.get("count"))||b.result.rows.size()!=6||b.regions.size()!=24)
                throw new AssertionError("Synthetic reference mismatch");
            Workflow program=new Workflow("IF",2,16);
            program.add("VISION "+new VisionRecipe(1,16,50,6,false,new CorrectionModel()).code());
            program.add("MEASURE");
            Analysis trial=program.begin(VisualDemo.make(22),false);
            if(trial.vision==null||trial.stages.size()!=1||!trial.regions.get(0).contains(266,60))throw new AssertionError("Visual replay failed");
            System.out.println("BrightNet C1 to C2 workflow | area "+trial.result.summary.get("roiPixels")+" px2 | OK");
            float[] prob=VisionRecipe.predict(a.gray,true);
            float max=0;for(float v:prob){if(!Float.isFinite(v)||v<0||v>1)throw new AssertionError("Score");max=Math.max(max,v);}
            if(max<=.5f)throw new AssertionError("Missing signal");
            System.out.println(NuclearNet.VERSION+" / peak "+max+" | OK");
            for(int mode:new int[]{3,4}){
                MethodChoice.Pick pick=VisionRecipe.infer(a.gray,mode);
                if(pick.base.length!=prob.length||pick.disputed==null)throw new AssertionError("Auto method");
                System.out.println(MethodChoice.IDS[mode]+" | auto selection OK");
            }
            System.out.println("FijiPilot "+VERSION+" / ImageJ "+IJ.getVersion()+" | IF 72 particles | WB 6 pairs | OK");
            return;
        }
        new ImageJ(ImageJ.STANDALONE);
        SwingUtilities.invokeLater(Desk::open);
    }
}

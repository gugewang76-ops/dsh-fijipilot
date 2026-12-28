package lens;
import ij.ImagePlus;
import ij.gui.Line;
import ij.gui.PointRoi;
import ij.gui.PolygonRoi;
import ij.gui.Roi;
import ij.process.ByteProcessor;
import ij.process.FloatProcessor;
import ij.process.ImageProcessor;
import ij.process.ShortProcessor;
import java.util.*;

/** No external images or GUI required. */
public final class DenseTest {
    private static int checks;
    private static void ok(boolean value,String label){
        if(!value)throw new AssertionError(label);
        checks++;
    }
    private static void invalid(Runnable action,String label){
        try{action.run();}
        catch(IllegalArgumentException expected){checks++;return;}
        throw new AssertionError("unexpected acceptance: "+label);
    }
    private static Params params(boolean dense){
        Params p=new Params();
        p.low=65;p.high=255;p.minArea=40;
        p.threshold="fixed";p.watershed=true;p.splitTouching=true;p.dense=dense;
        return p;
    }
    private static void checkLabels(Result result,ImagePlus src){
        int n=result.rows.size();
        int[] size=new int[n+1];double[] sum=new double[n+1];
        ImageProcessor labels=result.instances.getProcessor();
        for(int i=0;i<labels.getPixelCount();i++){
            int id=(int)labels.getf(i);
            if((id==0)!=(result.mask.getProcessor().get(i)==0))throw new AssertionError("mask mismatch");
            size[id]++;sum[id]+=src.getProcessor().getf(i);
        }
        int count=0;
        for(int i=1;i<=n;i++){
            Map<String,String> row=result.rows.get(i-1);
            if(Integer.parseInt(row.get("id"))!=i || size[i]==0 || size[i]!=Integer.parseInt(row.get("pixels")) ||
               sum[i]!=Double.parseDouble(row.get("rawSum")))throw new AssertionError("row identity");
            if(i<=5000 && !result.outlines.get(i-1).getName().equals("Particle-"+i))throw new AssertionError("outline identity");
            count+=size[i];
        }
        ok(n==Integer.parseInt(result.summary.get("count")) && count==Integer.parseInt(result.summary.get("positivePixels")),
           "summary and labels disagree");
        ok(result.suspects.size()<=30,"review list cap");
        for(Roi r:result.suspects){
            if(r.getName()==null || r.getName().length()<2 || !new java.awt.Rectangle(src.getWidth(),src.getHeight()).contains(r.getBounds()))
                throw new AssertionError("invalid review marker");
        }
    }
    private static void editing(boolean dense){
        Params p=params(dense);p.background=true;
        ImageProcessor ip=new ShortProcessor(112,72);
        for(int i=0;i<ip.getPixelCount();i++)ip.set(i,10);
        for(int y=12;y<52;y++)for(int x=14;x<54;x++)ip.set(x,y,120);
        for(int y=22;y<42;y++)for(int x=78;x<98;x++)ip.set(x,y,120);
        ip.set(71,18,80);
        ImagePlus im=new ImagePlus("manual",ip);
        im.getCalibration().setUnit("um");im.getCalibration().pixelWidth=.5;im.getCalibration().pixelHeight=.5;
        List<Roi> rois=Arrays.asList(new Roi(5,8,100,50),new Roi(0,0,4,4));
        Result before=Engine.analyze(im,p,rois);
        ok(before.rows.size()==2,"expected two rectangles");
        before.summary.put("channel","2");before.stages.add(new LinkedHashMap<>(before.summary));
        before.visionChecks=Collections.singletonList(new PointRoi(8,8));
        before.suspects.clear();
        before.suspects.add(new PointRoi(80,24));
        before.suspects.add(new PointRoi(16,19));
        for(Roi note:before.suspects)note.setName("待确认");
        short[] immutable=((short[])before.instances.getProcessor().getPixels()).clone();
        Result split=DenseEdit.split(im,p,rois,before,new Line(33,5,33,64));
        ok(before.rows.size()==2 && split.rows.size()==3 && split.suspects.size()==1,"split and review");
        ok(split.visionChecks.size()==1 && split.visionChecks.get(0)!=before.visionChecks.get(0),"preserve vision checks");
        checkLabels(split,im);
        for(String key:new String[]{"rawSum","mean","backgroundMean","ctcf","positivePixels","positiveArea",
                "thresholdPixels","removedSmall","removedEdge","channel"})
            ok(Objects.equals(before.summary.get(key),split.summary.get(key)),"lost "+key);
        ok("1".equals(split.summary.get("removedSmall")),"filtered pixel restored");
        ok(split.stages.equals(before.stages) && split.stages.get(0)!=before.stages.get(0),"lost earlier stage");
        for(Map<String,String> row:split.rows)ok(Double.parseDouble(row.get("correctedMean"))==110,"background correction");
        PointRoi marks=new PointRoi(new int[]{20,49},new int[]{20,22},2);
        Result merged=DenseEdit.merge(im,p,rois,split,marks);
        checkLabels(merged,im);
        ok(merged.rows.size()==2 && "2".equals(merged.summary.get("manualInstanceEdits")),"consecutive operations");
        ok(Arrays.equals(immutable,(short[])merged.instances.getProcessor().getPixels()),"split/merge changed foreground");
        ok(Arrays.equals(immutable,(short[])before.instances.getProcessor().getPixels()),"earlier labels were mutated");
        Result bent=DenseEdit.split(im,p,rois,merged,new PolygonRoi(new int[]{11,27,49,62},new int[]{9,23,38,51},4,Roi.POLYLINE));
        checkLabels(bent,im);
        Result area=DenseEdit.merge(im,p,rois,bent,new Roi(14,12,40,40));
        ok(area.rows.size()==2 && area.summary.get("manualInstanceEdits").equals("4"),"area merge");
        invalid(()->DenseEdit.split(im,p,rois,before,new Line(4,2,55,2)),"outside foreground");
        invalid(()->DenseEdit.split(im,p,rois,before,new Line(25,41,44,41)),"incomplete cut");
        invalid(()->DenseEdit.split(im,p,rois,before,new Line(6,32,109,32)),"multiple objects");
        invalid(()->DenseEdit.split(im,p,rois,before,new Roi(30,12,2,40)),"rectangle is not a cut");
        invalid(()->DenseEdit.merge(im,p,rois,before,new Roi(10,10,90,50)),"disconnected objects");
        invalid(()->DenseEdit.merge(im,p,rois,before,new PointRoi(2,1)),"background point");
        invalid(()->DenseEdit.merge(im,p,rois,before,new Roi(13,13,19,19)),"single label");
        Params stricter=p.copy();stricter.minArea=200;
        invalid(()->DenseEdit.split(im,stricter,rois,before,new Line(16,4,16,66)),"new part below minimum");
        Params changed=p.copy();changed.low=99;
        invalid(()->DenseEdit.split(im,changed,rois,before,new Line(30,4,30,66)),"stale labels");
    }
    private static void dense(){
        int w=492,h=386;
        ByteProcessor ip=new ByteProcessor(w,h);
        Random random=new Random(4512);
        for(int pair=0;pair<70;pair++){
            int x=23+pair%7*70,y=18+pair/7*38;
            int gap=13+random.nextInt(16);
            for(int j=-16;j<=16;j++)for(int i=-16;i<=gap+16;i++){
                int k=(y+j)*w+x+i;
                double d=Math.min(Math.hypot(i,j),Math.hypot(i-gap,j));
                int value=(int)Math.max(0,191-8*d+random.nextGaussian()*4);
                ip.set(k,Math.max(ip.get(k),value));
            }
        }
        ImagePlus src=new ImagePlus("synthetic",ip);
        byte[] original=(byte[])ip.getPixelsCopy();
        Params p=params(true);
        List<Roi> rois=Collections.emptyList();
        Result baseline=Engine.analyze(src,params(false),rois);
        Result result=Engine.analyze(src,p,rois);
        checkLabels(result,src);
        ok(baseline.suspects.isEmpty() && !baseline.summary.containsKey("denseBeforeCount"),"legacy path changed");
        ok(!result.suspects.isEmpty(),"missing review markers");
        ok(Arrays.equals((byte[])baseline.mask.getProcessor().getPixels(),(byte[])result.mask.getProcessor().getPixels()),"foreground changed");
        ok(Integer.parseInt(result.summary.get("denseBeforeCount"))==baseline.rows.size() &&
           result.rows.size()==baseline.rows.size()+Integer.parseInt(result.summary.get("denseAutoSplits"))
                -Integer.parseInt(result.summary.get("denseAutoMerges")),"auto action counts");
        ok(Arrays.equals(original,(byte[])ip.getPixels()),"source was modified");
        Result replay=Engine.analyze(src,p,rois);
        ok(Arrays.equals((short[])replay.instances.getProcessor().getPixels(),(short[])result.instances.getProcessor().getPixels()),
           "replay differed");
        for(int bits:new int[]{16,32}){
            ImageProcessor raw=bits==16?new ShortProcessor(w,h):new FloatProcessor(w,h);
            for(int i=0;i<original.length;i++)raw.setf(i,bits==16?ip.get(i)*128:ip.get(i)*.5f-50);
            ImagePlus scaled=new ImagePlus("scaled",raw);
            Params q=p.copy();q.low=bits==16?65*128:65*.5-50;q.high=bits==16?255*128:255*.5-50;
            Result r=Engine.analyze(scaled,q,rois);
            checkLabels(r,scaled);
            ok(Arrays.equals((short[])r.instances.getProcessor().getPixels(),(short[])result.instances.getProcessor().getPixels()),
               "affine brightness mismatch");
        }
        p.watershed=false;
        ok(Engine.analyze(src,p,rois).instances==null,"dense without watershed");
        p.watershed=true;p.splitTouching=false;
        ok(Engine.analyze(src,p,rois).instances==null,"dense without splitTouching");
    }
    private static void flatDisk(){
        for(int bits:new int[]{8,16,32}){
            ImageProcessor ip=bits==8?new ByteProcessor(130,130):bits==16?new ShortProcessor(130,130):new FloatProcessor(130,130);
            ip.setValue(230);ip.fillOval(40,40,50,50);
            ImagePlus input=new ImagePlus("flat disk",ip);
            Params p=params(false);p.low=50;
            Result old=Engine.analyze(input,p,Collections.emptyList());
            p.dense=true;
            Result dense=Engine.analyze(input,p,Collections.emptyList());
            ok(old.rows.size()==1 && dense.rows.size()==1,"uniform disk split in "+bits+" bits: "+old.rows.size()+" -> "+dense.rows.size());
            ok(Arrays.equals((short[])old.instances.getProcessor().getPixels(),(short[])dense.instances.getProcessor().getPixels()),"uniform disk labels");
            ok(dense.suspects.isEmpty(),"uniform disk should not require a learned intensity correction");
        }
    }
    public static void main(String[] args){
        flatDisk();
        editing(false);editing(true);dense();
        System.out.println("DenseTest OK: "+checks+" checks");
    }
}

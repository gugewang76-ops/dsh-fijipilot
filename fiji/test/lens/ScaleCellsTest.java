package lens;

import ij.*;
import ij.gui.*;
import ij.process.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static lens.ExperimentTest.*;

/** Model integrity, odd image dimensions and measured-pixel invariants. */
public final class ScaleCellsTest {
    static ImagePlus scene(int bits,int drift,boolean flat){
        int w=337,h=265;
        ImageProcessor base=bits==8?new ByteProcessor(w,h):bits==16?new ShortProcessor(w,h):new FloatProcessor(w,h);
        ImageProcessor stain=base.createProcessor(w,h),read=base.createProcessor(w,h);
        Random rnd=new Random(6359);
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            double u=x+drift+(y/115%2)*7;
            double dx=u%113-54,dy=y%114-52;
            double r=Math.hypot(dx*.94+dy*.18,dy*1.03);
            double a=12+rnd.nextInt(8)+168/(1+Math.exp((r-17)/1.8));
            double b=11+rnd.nextInt(7)+107/(1+Math.exp((r-46)/3.0))+41*Math.exp(-Math.pow((r-20)/6,2));
            int factor=bits==16?257:1;
            base.setf(x,y,(int)a*factor);
            stain.setf(x,y,(int)b*factor);
            read.setf(x,y,flat?0:bits==32?(float)((x-y)*.0715-1.25):((x*5+y)%248)*factor);
        }
        ImageStack stack=new ImageStack(w,h);
        stack.addSlice("C1",base);stack.addSlice("C2",stain);stack.addSlice("C3",read);
        ImagePlus im=new ImagePlus("Three",stack);im.setDimensions(3,1,1);return im;
    }
    static Analysis run(ImagePlus im,String mode,int minimum){
        Params p=new Params();p.channel=3;p.threshold="fixed";p.low=0;p.high=im.getBitDepth()==8?255:65535;
        Analysis a=new Analysis(im,p,null);
        new CellPlan(1,mode.startsWith("scales")?1:2,true,minimum,mode).run(a);return a;
    }
    static void refusal(Runnable action){
        try{action.run();throw new AssertionError("invalid data accepted");}catch(IllegalArgumentException expected){tests++;}
    }
    static void validation()throws Exception{
        for(String path:new String[]{ScaleMap.NUC_PATH,ScaleMap.CELL_PATH}){
            int magic=path.equals(ScaleMap.NUC_PATH)?ScaleMap.NUCLEAR:ScaleMap.CULTURE;
            try(InputStream in=ScaleMap.class.getResourceAsStream(path)){
                new MosaicMap.Model(in,magic);tests++;
            }
            try(InputStream in=ScaleMap.class.getResourceAsStream(path)){
                new MosaicMap.Model(in,magic==ScaleMap.NUCLEAR?0x46504d31:0x46505337);
                throw new AssertionError("wrong model");
            }catch(IOException expected){tests++;}
        }
        for(String bad:new String[]{"scales","scales9","scales09","scales-1","U2OS","u2os1","scales4 "})
            refusal(()->new CellPlan(1,1,true,0,bad));
        refusal(()->new CellPlan(1,1,true,0,"u2os"));
        refusal(()->new CellPlan(1,2,false,0,"u2os"));
        refusal(()->new CellPlan(1,2,true,0,"scales0"));
        refusal(()->new ScaleMap(new ByteProcessor(63,90),null));
        refusal(()->new ScaleMap(new ByteProcessor(128,128),new ShortProcessor(128,128)));
        refusal(()->new ScaleMap(new ByteProcessor(128,128),null));
        ImagePlus bad=scene(8,0,true);
        bad.getStack().setPixels(bad.getStack().getPixels(1),2);
        refusal(()->run(bad,"u2os",0));
        bad.getStack().setPixels(new byte[337*265],2);
        refusal(()->run(bad,"u2os",0));
    }
    static void pooling(){
        int w=347,h=287;
        ImageProcessor n=new ShortProcessor(w,h),b=new ShortProcessor(w,h);
        Random random=new Random(992403);
        for(int i=0;i<w*h;i++){n.set(i,random.nextInt(1700));b.set(i,random.nextInt(3900));}
        n.set(w*h-1,65535);b.set(w*h-1,65535);
        for(boolean paired:new boolean[]{false,true}){
            ScaleMap m=new ScaleMap(n,paired?b:null,512),z=new ScaleMap(n,paired?b:null,64);
            check(m.nuclear.z[m.nuclear.z.length-1]>1,"odd edge included");
            check(m.nx==(w+m.stride-1)/m.stride&&m.ny==(h+m.stride-1)/m.stride,"size");
            for(int i=0;i<m.scores.length;i++){
                check(Arrays.equals(m.scores[i],z.scores[i]),"tiled parity");
                float[] t=m.full(i);
                check(t.length==w*h&&t[0]==m.scores[i][0]&&t[t.length-1]>0,"edge interpolation");
            }
        }
    }
    static void field(String mode,Path dir)throws Exception{
        boolean paired=mode.equals("u2os");
        Analysis a=run(scene(8,0,false),mode,0),b=run(scene(16,0,true),mode,0),c=run(scene(32,0,false),mode,0);
        int n=a.result.rows.size();
        check(n>0&&a.needsReview&&a.result.instances!=null,"segmentation "+mode);
        check((paired?ScaleCells.U2OS:ScaleCells.SCALES).equals(MethodTrial.algorithm(a)),"identity");
        check(PointContour.supported(a)==!mode.equals("scales3")&&NuclearPairs.supported(a)==mode.equals("scales0"),"point scope");
        refusal(()->PointContour.network(a));
        check(PixelGuard.same(a.result.instances,b.result.instances)&&PixelGuard.same(a.result.instances,c.result.instances),"bit depth or channel leaked");
        check(!ShapeModel.key(a).equals(ShapeModel.key(b))&&!ShapeModel.key(a).equals(ShapeModel.key(c)),"depth-specific bank");
        check(ShapeModel.key(a).startsWith(paired?"if-u2os1-n":"if-"+mode+"-n"),"bank");
        FloatCellsTest.audit(c);CellAudit.verify(a.gray,a.result);
        for(Map<String,String> row:b.result.rows)check("0".equals(row.get("rawSum")),"measurement");
        HashSet<Integer> current=new HashSet<>();CellCheck first=null;
        BitSet outside=new BitSet();ImageProcessor mask=a.result.instances.getProcessor();
        for(CellCheck q:a.cellOutput.checks){
            int idx=q.y*mask.getWidth()+q.x;
            check(q.features!=null&&q.features.length==17&&q.rank>0&&q.rank<1,"features");
            check(CellCheck.point(a,new PointRoi(q.x,q.y))==q,"lookup by anchor");
            if(q.id>0){
                int mapped=(int)mask.getf(idx);
                check(mapped>0&&current.add(mapped),"one-to-one mapping");
                if(first==null)first=q;
            }else{
                check(q.missed!=null&&Arrays.binarySearch(q.missed,idx)>=0,"reserve anchor");
                for(int at:q.missed){
                    if(!q.rimConflict&&mask.getf(at)!=0||outside.get(at))throw new AssertionError("overlap");
                    outside.set(at);
                }
            }
        }
        check(first!=null&&current.size()==n,"all anchors");
        int old=(int)mask.getf(first.x,first.y);
        CellCheck.edit(a,first,0,null);
        check(a.result.rows.size()==n-1&&a.result.instances.getProcessor().getf(first.x,first.y)==0,"exclude correct object");
        check(old>0&&mask.getf(first.x,first.y)==old,"original mask");
        byte[] payload=InstanceLearner.feedback(null,a);
        ShapeModel learned=new ShapeModel(ShapeModel.key(a),UUID.randomUUID().toString(),payload,true);
        a.undo();check(PixelGuard.same(a.result.instances,c.result.instances),"undo");
        Analysis later=run(scene(8,7,false),mode,0);
        ImagePlus original=later.result.instances.duplicate();
        learned.run(later);check(PixelGuard.same(later.result.instances,original),"personal ranking");
        refusal(()->learned.run(c));
        Workflow flow=Workflow.start(a);flow.add("MEASURE");
        Path path=dir.resolve(mode+".fpflow");flow.save(path);
        Analysis replay=Workflow.load(path).begin(scene(8,7,false),false);
        check(replay.needsReview&&PixelGuard.same(replay.result.instances,original)&&mode.equals(replay.cellPlan.method),"fresh template");
        Analysis high=run(scene(8,0,false),mode,999999);
        check(high.result.rows.isEmpty()&&high.cellOutput.checks.isEmpty(),"respect minimum");
        if(!paired){
            MethodTrial cmp=new MethodTrial(a,true);
            check(MosaicNuclei.NAME.equals(MethodTrial.algorithm(cmp.other)),"compare original tissue");
        }
        System.out.println(mode+" instances="+n);
    }
    public static void main(String[] args)throws Exception{
        tests=0;validation();pooling();
        for(String method:new String[]{"u2os","scales0","scales3"})field(method,Paths.get(args[0]));
        System.out.println("ScaleCellsTest OK "+tests);
    }
}

package lens;
import ij.*;
import ij.process.*;
import java.nio.file.*;
import java.util.*;
import java.io.*;
import static lens.ExperimentTest.*;

/** A synthetic, asymmetric field for functional checks, not an accuracy benchmark. */
public final class MosaicNucleiTest {
    static void nearest(){
        Random r=new Random(313);
        for(int s=0;s<180;s++){
            int w=1+r.nextInt(24),h=1+r.nextInt(20);
            int[] seeds=new int[w*h];
            for(int j=0;j<s%20;j++){int k=r.nextInt(w*h);seeds[k]=k+1;}
            int[] chosen=MosaicRegions.nearest(seeds,w,h);
            for(int y=0;y<h;y++)for(int x=0;x<w;x++){
                int best=0,d=Integer.MAX_VALUE;
                for(int a=0;a<w;a++)for(int b=0;b<h;b++)if(seeds[b*w+a]!=0){
                    int dist=(x-a)*(x-a)+(y-b)*(y-b);
                    if(dist<d){d=dist;best=seeds[b*w+a];}
                }
                check(chosen[y*w+x]==best,"nearest or tie order: "+s+" "+x+","+y+" "+chosen[y*w+x]+" != "+best);
            }
        }
        int[] longRow=new int[150001];longRow[0]=9;longRow[150000]=5;
        int[] res=MosaicRegions.nearest(longRow,longRow.length,1);
        check(res[75000]==9&&res[75001]==5,"wide squared distance overflow");
    }
    static void geometry(){
        int w=112,h=80;
        float[][] maps=new float[4][w*h];
        for(int y=13;y<=65;y++)for(int x=3;x<109;x++){
            int k=y*w+x;
            if(x==70||x==71)continue;
            maps[0][k]=.91f;
            if(Math.abs(x-24)<4||Math.abs(x-51)<4)maps[2][k]=.93f;
            if(Math.abs(x-90)<4)maps[2][k]=.42f;
        }
        List<MosaicRegions.Part> p=new MosaicRegions(w,h,maps,MosaicNuclei.DEFAULT).parts();
        check(p.size()==3,"two centres and separate island");
        int seeds=0,reserve=0;BitSet all=new BitSet();
        for(MosaicRegions.Part part:p){
            if(part.seeded)seeds++;else reserve++;
            check(Arrays.binarySearch(part.pixels,part.anchor)>=0,"anchor");
            for(int k:part.pixels){check(!all.get(k),"duplicate pixel");all.set(k);check((k%w<70)==part.seeded,"crossed the moat");}
        }
        check(seeds==2&&reserve==1,"counts");
        check(all.cardinality()==104*53,"unexpected pixel change");
    }
    static ImagePlus paired(int shift,int bits,boolean flat){
        int w=203,h=155;
        ImageProcessor nuc=bits==8?new ByteProcessor(w,h):bits==16?new ShortProcessor(w,h):new FloatProcessor(w,h);
        ImageProcessor target=nuc.createProcessor(w,h);
        Random rand=new Random(785);
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            int u=x+shift,v=y+shift%3;
            double rad=Math.hypot((u%34-17)*.92,(v%32-16)*1.05);
            int i=u/34+v/32*7;
            double amp=i%4==0?70:154;
            int z=8+rand.nextInt(10)+(int)(amp/(1+Math.exp((rad-12-.6*(i%3))/1.65)));
            nuc.setf(x,y,bits==16?z*257:z);
            target.setf(x,y,flat?0:bits==32?(float)(x*.25-y*.125-42.625):bits==16?53000+x*x%9600:(3*x+y*y)%240);
        }
        ImageStack stack=new ImageStack(w,h);stack.addSlice("C1",nuc);stack.addSlice("C2",target);
        ImagePlus im=new ImagePlus("Tissue",stack);im.setDimensions(2,1,1);return im;
    }
    static Analysis run(ImagePlus im,int radius){
        Analysis a=CompactNucleiTest.plain(im);
        new CellPlan(1,1,true,0,"mosaic"+radius).run(a);return a;
    }
    static void packageCheck()throws Exception{
        try(InputStream stream=MosaicMap.class.getResourceAsStream(MosaicMap.RESOURCE)){
            ByteArrayOutputStream buf=new ByteArrayOutputStream();
            byte[] b=new byte[4096];int got;while((got=stream.read(b))>0)buf.write(b,0,got);
            byte[] all=buf.toByteArray();MosaicMap.verify(new ByteArrayInputStream(all));
            all[41]^=2;reject(()->MosaicMap.verify(new ByteArrayInputStream(all)));
            reject(()->MosaicMap.verify(new ByteArrayInputStream(Arrays.copyOf(all,365))));
            reject(()->MosaicMap.verify(null));
        }
    }
    public static void main(String[] args)throws Exception{
        tests=0;nearest();geometry();packageCheck();
        for(String wrong:new String[]{"mosaic","mosaic10","mosaic9","mosaic-1","mosaicx","MOSAIC2","mosaic03"})reject(()->new CellPlan(1,1,true,0,wrong));
        reject(()->new CellPlan(1,2,true,0,"mosaic2"));
        reject(()->new MosaicNuclei(new ByteProcessor(9,300),0,0));
        Analysis flat=run(new ImagePlus("zero",new ByteProcessor(64,64)),0);
        check(flat.result.rows.isEmpty()&&!flat.result.warnings.isEmpty(),"flat source");
        ImagePlus image=paired(0,8,false);ImageProcessor ip=image.getStack().getProcessor(1);
        MosaicMap.Maps m=MosaicMap.predict(ip),tile=MosaicMap.predict(ip,48);
        check(Arrays.deepEquals(m.half,tile.half),"odd image tiling should be exact");
        Analysis a=run(image,0),bright=run(paired(0,16,false),0),zero=run(paired(0,8,true),0),rim=run(paired(0,8,false),2);
        int n=a.result.rows.size();
        check(n>=8&&MosaicNuclei.NAME.equals(a.result.summary.get("seedAlgorithm")),"DAPI instance output");
        check(!a.result.summary.containsKey("cellPercent")&&!a.result.summary.containsKey("bodyChannel"),"not whole-cell percentages");
        check(a.result.summary.get("maskSource").equals("mosaic-nuclei")&&a.cellPlan.code().endsWith("mosaic0"),"method tag");
        check(PixelGuard.same(a.result.instances,zero.result.instances),"measurement leakage");
        check(PixelGuard.same(a.result.instances,bright.result.instances),"8/16 linear change");
        check(a.cellOutput.nuclearCore.equals(rim.cellOutput.nuclearCore)&&n==rim.result.rows.size(),"rim count");
        for(Analysis q:Arrays.asList(a,bright,zero,rim))CompactNucleiTest.verify(q);
        for(Map<String,String> r:zero.result.rows)check("0".equals(r.get("rawSum")),"zero readout");
        Analysis raw=run(paired(0,32,false),0);
        check(PixelGuard.same(a.result.instances,raw.result.instances),"integer valued float mapping");
        ImageProcessor f=raw.gray.getProcessor(),labels=raw.result.instances.getProcessor();double[] sums=new double[n+1];
        for(int i=0;i<f.getPixelCount();i++)sums[(int)labels.getf(i)]+=f.getf(i);
        int below=0,above=0;
        for(int i=1;i<=n;i++){
            double measured=Double.parseDouble(raw.result.rows.get(i-1).get("rawSum"));
            check(Math.abs(measured-sums[i])<1e-5,"raw float "+i+" "+measured+" != "+sums[i]);
            if(sums[i]<0)below++;if(sums[i]>0)above++;
        }
        check(below>0&&above>0,"exercise both signs: "+below+" / "+above);
        ImagePlus bad=paired(1,32,false);bad.getStack().getProcessor(1).setf(0,Float.NaN);reject(()->run(bad,0));
        CellCheck counted=null;
        for(CellCheck q:a.cellOutput.checks)if(q.id>0){counted=q;break;}
        check(counted!=null,"counted");
        CellCheck.edit(a,counted,0,null);check(a.result.rows.size()==n-1,"manual exclude");
        byte[] payload=InstanceLearner.feedback(null,a);
        ShapeModel learned=new ShapeModel(ShapeModel.key(a),UUID.randomUUID().toString(),payload,true);
        Analysis later=run(paired(2,8,false),0);
        ImagePlus original=later.result.instances.duplicate();
        learned.run(later);check(PixelGuard.same(later.result.instances,original),"cannot change masks on rank");
        reject(()->learned.run(rim));
        a.undo();check(a.result.rows.size()==n,"manual undo");
        MethodTrial compare=new MethodTrial(a,true);
        check(CompactNuclei.SECTION.equals(MethodTrial.algorithm(compare.other)),"contrast section");
        check(new MethodTrial(a).other.cellPlan.method.equals("mosaic2"),"rim method");
        Workflow flow=Workflow.start(a);flow.add("MEASURE");
        Path fpath=Paths.get(args[0],"mosaic.fpflow");flow.save(fpath);
        Analysis replay=Workflow.load(fpath).begin(paired(2,8,false),false);
        check(PixelGuard.same(replay.result.instances,original)&&replay.needsReview&&!replay.hold.isEmpty(),"new image replay and review");
        ip.set(2,222);reject(()->PixelGuard.check(a));
        System.out.println("MosaicNucleiTest OK "+tests+" checks instances="+n);
    }
}

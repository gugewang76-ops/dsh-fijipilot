package lens;

import ij.*;
import ij.gui.Roi;
import ij.process.*;
import java.util.*;
import java.nio.file.*;
import java.math.BigDecimal;
import static lens.ExperimentTest.*;

public final class FieldEdgesTest {
    static int verify(Analysis a)throws Exception{
        Result r=a.result;int w=a.gray.getWidth(),h=a.gray.getHeight();
        ImageProcessor raw=a.gray.getProcessor(),labels=r.instances.getProcessor();
        CellAudit.Output x=CellAudit.verify(a.gray,r);
        int[] flags=new int[r.rows.size()+1],areas=new int[flags.length];
        int count=0;
        for(int i=0;i<w*h;i++){
            int id=(int)labels.getf(i);if(id==0)continue;
            areas[id]++;
            if(i%w==0)flags[id]|=1;if(i/w==0)flags[id]|=2;
            if(i%w==w-1)flags[id]|=4;if(i/w==h-1)flags[id]|=8;
        }
        for(int i=1;i<flags.length;i++){
            if(flags[i]!=0)count++;
            check(flags[i]==x.borders.flags[i],"edge id "+i);
            Map<String,String> m=x.borders.objects(r).get(i-1);
            check(m.get("id").equals(""+i)&&m.get("pixels").equals(""+areas[i]),"id to pixels");
            check(m.get("sides").equals(FieldEdges.names(flags[i],false)),"image sides");
        }
        check(x.borders.edge==count&&r.summary.get("imageEdgeCount").equals(""+count),"corner counted twice");
        for(int code=0;code<3;code++){
            Map<String,String> row=x.locations.get(code);
            BigDecimal exact=BigDecimal.ZERO;int n=0,objects=0;
            for(int i=1;i<flags.length;i++)if(code==0||(flags[i]!=0)==(code==1))objects++;
            for(int i=0;i<w*h;i++){
                int id=(int)labels.getf(i);if(id==0||code!=0&&(flags[id]!=0)!=(code==1))continue;
                n++;exact=exact.add(new BigDecimal((double)raw.getf(i)));
            }
            check(Integer.parseInt(row.get("instances"))==objects&&Integer.parseInt(row.get("pixels"))==n,"object or pixel count");
            check(Double.parseDouble(row.get("rawSum"))==exact.doubleValue(),"signed integral");
            check(n==0?row.get("pixelMean").isEmpty():Double.parseDouble(row.get("pixelMean"))==exact.doubleValue()/n,"mean");
        }
        for(FieldEdges.Entry e:x.borders.pending(r)){
            check(e.cell==ReviewPins.cell(r.suspects,e.index),"routing");
            if(e.cell.id>0)check(e.id==labels.getf(e.cell.x,e.cell.y)&&e.mask==flags[e.id],"renumber");
            else check(e.id==0&&e.row().get("includedId").isEmpty(),"omitted changed totals");
        }
        return count;
    }
    public static void main(String[] args)throws Exception{
        tests=0;Path root=Files.createTempDirectory(Paths.get(args[0]),"edges-");
        for(int bits:new int[]{8,16,32}){
            Analysis a=MosaicNucleiTest.run(MosaicNucleiTest.paired(15,bits,false),0);
            int n=verify(a);check(n>0&&n<a.result.rows.size(),"realistic edge and interior "+n);
            FieldEdges x=new FieldEdges(a.result);
            check(x.sides(new int[]{0,x.w*x.h-1})==15&&x.sides(new int[]{x.w+1})==0,"all sides");
            check(x.sides(new int[]{x.w-1})==6,"corner");
            CellCheck q=null;
            for(CellCheck t:a.cellOutput.checks)if(t.id>0&&x.flags[t.id]!=0){q=t;break;}
            check(q!=null,"counted edge missing");CellCheck.edit(a,q,0,null);
            check(verify(a)==n-1,"remove and renumber");a.undo();check(verify(a)==n,"restore edge");
            if(bits==8){
                CellAuditTest.save(root,a);
                Path sample=root.resolve("Sample-QC");
                check(Files.readAllLines(sample.resolve("image-edge.csv")).size()==4,"3 groups");
                check(Files.readAllLines(sample.resolve("edge-objects.csv")).size()==a.result.rows.size()+1,"object mapping");
                check(Files.readAllLines(sample.resolve("edge-candidates.csv")).size()==x.pending(a.result).size()+1,"candidate mapping");
                a.result.summary.put("imageEdgeCount","0");reject(()->CellAuditTest.save(root,a));
            }
            verify(MosaicNucleiTest.run(MosaicNucleiTest.paired(7,bits,false),4));
        }
        Analysis blank=MosaicNucleiTest.run(new ImagePlus("blank",new ByteProcessor(48,48)),0);
        check(verify(blank)==0,"empty view");
        Analysis scene=PointContourTest.scene();check(verify(scene)==0,"whole cell");
        CellCheck.edit(scene,null,3,new Roi(0,0,10,14));
        check(verify(scene)==1,"manual addition");
        scene.undo();check(verify(scene)==0,"remove manual");
        System.out.println("FieldEdgesTest OK "+tests);
    }
}

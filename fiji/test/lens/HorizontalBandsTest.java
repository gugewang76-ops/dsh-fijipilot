package lens;

import ij.ImagePlus;
import ij.IJ;
import ij.gui.Roi;
import ij.process.*;
import java.awt.Rectangle;
import java.nio.file.*;
import java.util.*;

/** Fresh binding must not tile the whole image into a fixed grid. */
public final class HorizontalBandsTest {
    static int checks;
    static void expect(boolean ok,String reason){checks++;if(!ok)throw new AssertionError(reason);}
    static void refuse(Runnable r){try{r.run();throw new AssertionError("accepted invalid edit");}catch(IllegalArgumentException expected){checks++;}}
    static ImagePlus strip(int count,int gap,boolean light,boolean paired,double tilt,int depth){
        int pitch=60,w=count*pitch+462,h=paired?480:402;
        ImageProcessor ip=depth==8?new ByteProcessor(w,h):depth==16?new ShortProcessor(w,h):new FloatProcessor(w,h);
        Random noise=new Random(1171);
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            double v=224+1.2*noise.nextGaussian()+3*Math.sin(x*.014);
            if(x>180&&x<180+count*pitch){
                int lane=(x-180)/pitch;
                double dx=(x-180)%pitch-30;
                if(lane!=gap)for(int j=0;j<(paired?2:1);j++){
                    double cy=165+j*128+Math.rint(2*Math.sin(lane))+tilt*(x-w*.5);
                    double dy=(y-cy)/(3.6+.4*Math.cos(lane));
                    double strength=j==1?154:lane==2?26:72+50*(1+Math.cos(lane*1.7));
                    v-=strength*Math.exp(-dy*dy*.5)/(1+Math.exp((Math.abs(dx)-22)/1.3));
                }
            }
            if(light)v=254-v;
            ip.setf(x,y,(float)(depth==8?v:depth==16?v*225:v*.035-5.5));
        }
        return new ImagePlus("WB demo",ip);
    }
    static Analysis make(ImagePlus im){Params p=new Params();p.mode="WB";return new Analysis(im,p,null,true);}
    static double total(ImageProcessor ip,Rectangle b){
        double sum=0;
        for(int y=b.y;y<b.y+b.height;y++)for(int x=b.x;x<b.x+b.width;x++)sum+=ip.getf(x,y);
        return sum;
    }
    static void verify(Analysis a){
        int n=BandEdits.count(a);
        expect(n>0&&a.regions.size()==n*2,"incomplete regions");
        for(int i=0;i<n;i++){
            int lane=i%a.p.lanes;String key=i<a.p.lanes?"target":"reference";
            Rectangle r=a.regions.get(i).getBounds(),b=a.regions.get(i+n).getBounds();
            ImageProcessor ip=a.gray.getProcessor();double sum=total(ip,r),bg=total(ip,b)/(b.width*b.height);
            double net=(a.p.dark?-1:1)*(sum-r.width*r.height*bg);
            Map<String,String> v=a.result.rows.get(lane);
            expect(Math.abs(Double.parseDouble(v.get(key+"RawSum"))-sum)<Math.max(1e-5,Math.abs(sum)*1e-6),"raw sum");
            expect(Math.abs(Double.parseDouble(v.get(key+"Net"))-net)<Math.max(1e-5,Math.abs(net)*1e-6),"net");
            for(int k=0;k<n;k++)if(k!=i)expect(!r.intersects(a.regions.get(k).getBounds()),"overlap");
        }
    }
    static void inputs(){
        for(boolean light:new boolean[]{false,true})for(int depth:new int[]{8,16,32}){
            for(int count:new int[]{5,9,12}){
                Analysis a=make(strip(count,-1,light,false,0,depth));
                expect(a.p.rows==1&&a.p.lanes==count&&a.p.dark!=light,"layout "+depth+" "+count);
                for(int k=0;k<count;k++){
                    Rectangle r=a.regions.get(k).getBounds();
                    expect(r.contains(210+k*60,165)&&r.width>2*r.height,"position "+k);
                }
                verify(a);
            }
        }
        Analysis tilted=make(strip(9,-1,false,false,.079,8));
        expect(tilted.p.lanes==9&&tilted.p.rows==1,"tilt");
        for(int k=0;k<9;k++){
            int x=210+60*k;
            expect(tilted.regions.get(k).getBounds().contains(x,165+.079*(x-tilted.gray.getWidth()*.5)),"tilt point");
        }
        Analysis pair=make(strip(7,-1,false,true,0,8));
        expect(pair.p.rows==2&&pair.p.lanes==7,"paired");
        verify(pair);
        for(Map<String,String> row:pair.result.rows)expect(!row.get("ratio").isEmpty(),"paired net");
        refuse(()->BandEdits.remove(pair,1));refuse(()->BandEdits.split(pair,1,272));
        HorizontalBands.Plan only=HorizontalBands.find(pair.gray,new Rectangle(150,246,485,98),0);
        expect(only!=null&&!only.paired&&only.lanes()==7&&only.boxes.get(0).contains(210,293),"full-resolution crop");
        Analysis none=make(new ImagePlus("empty",new ByteProcessor(451,190)));
        expect(BandEdits.count(none)==0&&none.result.rows.isEmpty()&&none.overlay().size()==0,"blank");
        refuse(none::requireReady);refuse(none::estimate);
        expect(none.wbPlaceholder()&&none.result.rows.isEmpty(),"no arbitrary grid on retry");
        BandEdits.append(none,new Rectangle(50,82,44,16));expect(none.result.rows.size()==1,"seed");
        BandEdits.remove(none,0);expect(none.wbPlaceholder()&&none.result.rows.isEmpty(),"remove last");
        none.undo();none.undo();expect(none.wbPlaceholder()&&!none.protectedRegions(),"undo empty");
    }
    static void edits(){
        Analysis a=make(strip(9,3,false,false,0,8));
        expect(a.gaps.size()==1&&a.gaps.get(0).contains(390,165),"gap hypothesis");
        String rows=a.result.rows.toString();expect(a.result.rows.size()==8,"gap is not measured");
        BandEdits.dismiss(a,a.gaps.get(0));expect(a.gaps.isEmpty()&&rows.equals(a.result.rows.toString()),"dismiss");
        a.undo();expect(a.gaps.size()==1,"undo dismissal");
        BandEdits.append(a,a.gaps.get(0));expect(a.result.rows.size()==9&&a.gaps.isEmpty()&&a.locked.contains(3),"accept");
        verify(a);a.undo();
        int k=1;Rectangle region=a.regions.get(k).getBounds(),next=new Rectangle(region);
        next.y+=3;next.width-=4;BandEdits.change(a,k,next);verify(a);
        Rectangle bg=a.regions.get(8+k).getBounds();bg.y-=9;BandEdits.change(a,8+k,bg);
        expect(a.locked.contains(9),"background lock");
        refuse(()->BandEdits.split(a,k,270));refuse(()->BandEdits.change(a,k,bg));
        BandEdits.unlockBackground(a,9);BandEdits.split(a,k,270);
        expect(BandEdits.count(a)==9&&a.locked.contains(1)&&a.locked.contains(2),"split");verify(a);
        BandEdits.merge(a,1);expect(BandEdits.count(a)==8&&a.regions.get(k).getBounds().equals(next),"merge");verify(a);
        int history=a.history.size();
        refuse(()->BandEdits.append(a,next));refuse(()->BandEdits.remove(a,11));
        refuse(()->BandEdits.change(a,0,new Rectangle(-1,2,10,6)));
        expect(history==a.history.size(),"failed action changed history");
        while(!a.history.isEmpty())a.undo();
        expect(rows.equals(a.result.rows.toString())&&!a.protectedRegions(),"undo edits");
        BandEdits.remove(a,2);expect(a.protectedRegions(),"deletion must protect against remote rebind");
    }
    static void background(){
        ByteProcessor bp=new ByteProcessor(96,38);
        for(int y=0;y<38;y++)for(int x=0;x<96;x++)
            bp.set(x,y,y>=11&&y<27?64:y<11?200:180);
        ImagePlus raw=new ImagePlus("cropped",bp);
        Params p=new Params();p.mode="WB";p.autoBands=true;p.gap=3;p.lanes=p.rows=1;
        Roi band=new Roi(18,11,60,16);
        Result r=Engine.analyze(raw,p,Collections.singletonList(band));
        Map<String,String> values=r.rows.get(0);
        expect(r.outlines.get(0).getBounds().equals(new Rectangle(18,0,60,8)),"short same-width background");
        expect(values.get("status").contains("背景框较短")&&!values.get("status").contains("间距"),"flag short background");
        expect(Double.parseDouble(values.get("targetNet"))==60*16*(200-64),"scale mean by signal pixels");
        expect(Double.parseDouble(values.get("targetCheckNet"))==60*16*(190-64),"reflected short background");
        Result tall=Engine.analyze(raw,p,Arrays.asList(new Roi(17,20,60,4),new Roi(17,6,60,11)));
        expect(!tall.rows.get(0).get("targetCheckNet").isEmpty(),"reflected background at boundary");
        Result past=Engine.analyze(raw,p,Arrays.asList(new Roi(17,20,60,4),new Roi(17,5,60,11)));
        expect(past.rows.get(0).get("targetCheckNet").isEmpty(),"manual tall background projects past the image");
        p.autoBands=false;
        expect(Engine.analyze(raw,p,Collections.singletonList(band)).rows.get(0).get("targetNet").isEmpty(),"legacy fixed template");
        p.autoBands=true;
        expect(Engine.analyze(raw,p,Collections.singletonList(new Roi(18,6,60,26))).rows.get(0).get("targetNet").isEmpty(),"no usable background");
        expect(Engine.analyze(raw,p,Arrays.asList(band,new Roi(18,5,60,8))).rows.get(0).get("targetNet").isEmpty(),"manual conflict must stay blank");
        Analysis a=make(strip(7,-1,false,false,0,8));int n=BandEdits.count(a);
        Rectangle b=a.regions.get(n).getBounds();b.height-=2;
        BandEdits.change(a,n,b);Rectangle signal=a.regions.get(0).getBounds();signal.y+=1;
        BandEdits.change(a,0,signal);
        expect(a.regions.get(n).getBounds().equals(b),"manual background changed");
        expect(new ReviewGate(a,0,0,false).message.contains("背景框较短"),"export reminder");
        a.undo();a.undo();expect(!a.protectedRegions(),"manual background undo");
    }
    static void divisions(){
        // A long, flat footprint has no reliable optical minimum. Only
        // propose geometrical dividers until a person approves a cut.
        for(int pieces:new int[]{2,3}){
            Analysis a=make(strip(7,-1,false,false,0,8));
            expect(a.dividers.isEmpty(),"ordinary row");
            int k=2;
            HorizontalBands.Plan plan=new HorizontalBands.Plan();plan.dark=true;
            for(int j=0;j<7;j++){
                int count=j==k?pieces:1;
                plan.boxes.add(new Rectangle(183+60*j,156,60*count-6,19));j+=count-1;
            }
            plan.apply(a);a.compute();
            int rows=7-pieces+1;
            int[] cuts=a.dividers.get(k);
            expect(cuts!=null&&cuts.length==pieces-1&&a.result.rows.size()==rows,"dividers are suggestions");
            expect(a.result.rows.get(k).get("status").contains("建议分界"),"missing wide-box warning");
            String data=a.result.rows.toString();
            BandEdits.keep(a,k);
            expect(a.dividers.isEmpty()&&a.locked.contains(k)&&a.result.rows.size()==rows,"keep single");
            a.undo();expect(Arrays.equals(cuts,a.dividers.get(k))&&a.result.rows.toString().equals(data),"undo keep");
            refuse(()->BandEdits.split(a,k,322,313));
            expect(a.history.isEmpty(),"invalid proposal not transactional");
            BandEdits.split(a,k,cuts);
            expect(a.dividers.isEmpty()&&a.result.rows.size()==7,"accept split");
            for(int j=0;j<7;j++)expect(a.regions.get(j).getBounds().contains(210+60*j,165),"division centre");
            verify(a);a.undo();
            expect(a.result.rows.toString().equals(data)&&Arrays.equals(a.dividers.get(k),cuts),"atomic undo");
        }
    }
    public static void main(String[] args){
        inputs();edits();divisions();background();System.out.println("HorizontalBandsTest OK "+checks);
    }
}

package lens;

import ij.ImagePlus;
import ij.process.*;
import java.awt.Rectangle;
import java.util.Arrays;
import static lens.BlotLanes.Role.*;

/** Single-pitch warnings must never imply a decision or relabel a sample. */
public final class LaneSpacingTest {
    static int checks;
    static void need(boolean ok,String why){checks++;if(!ok)throw new AssertionError(why);}
    static void rejects(Runnable task){
        try{task.run();throw new AssertionError("invalid insertion accepted");}
        catch(IllegalArgumentException expected){checks++;}
    }
    static ImagePlus strip(boolean dark,int missed){
        int w=13*36+32,h=112;
        ImageProcessor ip=dark?new ShortProcessor(w,h):new ByteProcessor(w,h);
        ip.setValue(dark?49138:20);ip.fill();
        for(int i=0;i<13;i++){
            if(i+1==missed)continue;
            for(int y=48;y<63;y++)for(int x=16+i*36+7;x<16+i*36+29;x++)ip.set(x,y,dark?8101+i*220:180-i*3);
        }
        return new ImagePlus("SpacingStrip",ip);
    }
    static Rectangle box(){return new Rectangle(16,12,468,88);}
    static void run(){
        for(boolean dark:new boolean[]{true,false}){
            ImagePlus im=strip(dark,7);
            ImageProcessor ip=im.getProcessor(),copy=ip.duplicate();
            for(int delta:new int[]{0,4,-4,7,-7}){
                Rectangle b=box();b.x+=delta;
                LaneSpacing a=LaneSpacing.inspect(ip,b,12,dark);
                need(a!=null&&a.position==7&&a.current==12,"central low and common shift "+delta);
                need(a.hitsAfter>a.hitsBefore&&a.relative<=.31,"evidence");
                need(LaneSpacing.inspect(ip,b,13,dark)==null,"correct count");
            }
            need(LaneSpacing.inspect(strip(dark,0).getProcessor(),box(),13,dark)==null,"unbroken row");
            need(LaneSpacing.inspect(strip(dark,2).getProcessor(),box(),12,dark)==null,"do not infer edge gaps");
            need(LaneSpacing.inspect(ip,box(),12,!dark)==null,"wrong polarity");
            need(LaneSpacing.inspect(ip,new Rectangle(16,12,100,88),12,dark)==null,"narrow");
            need(LaneSpacing.inspect(ip,new Rectangle(16,12,468,16),12,dark)==null,"short");
            for(int i=0;i<ip.getPixelCount();i++)if(ip.get(i)!=copy.get(i))throw new AssertionError("source mutation");
            WholeBlot.Settings s=new WholeBlot.Settings();s.polarity=dark?-1:1;
            WholeBlot.Analysis result=new WholeBlot.Analysis(im,s,dark);
            WholeBlotGrid g=new WholeBlotGrid(result,box(),12,-1);
            LaneSpacing a=LaneSpacing.inspect(g);
            need(g.slots.length==12&&result.rows.isEmpty()&&g.spacingLog.isEmpty(),"reading a grid changed it");
            need(a.alert().contains("第 7 位"),"location");
            BlotLanes.Role[] roles={SAMPLE,SAMPLE,MARKER,SAMPLE,SAMPLE,SAMPLE,SAMPLE,DISPLAY,QUALITY,SAMPLE,EXCLUDED,SAMPLE};
            String[] names={"P1","P2","","P4","P5","P6","P7","","","P10","","P12"};
            BlotLanes before=new BlotLanes(roles,names);
            for(BlotLanes.Role choice:new BlotLanes.Role[]{SAMPLE,EMPTY}){
                BlotLanes b=a.insert(before,choice);
                need(b.n==13&&b.role(7)==choice&&b.code(7).isEmpty(),"unlabeled insertion");
                need(b.numbers().equals(choice==EMPTY?"3,7,9,10,12":"3,9,10,12"),"shifted omissions");
                for(int i=1;i<=12;i++){
                    int j=i<7?i:i+1;
                    need(b.role(j)==roles[i-1]&&b.code(j).equals(names[i-1]),"shifted "+i);
                }
                need(a.action(13,b).contains(choice.title)&&!a.action(13,b).contains("P7"),"role without name");
            }
            need(before.code(7).equals("P7")&&a.action(12,before).contains("沿用"),"original preserved");
            rejects(()->a.insert(before,MARKER));
            rejects(()->a.insert(BlotLanes.simple(13,""),EMPTY));
            rejects(()->a.action(13,before));
        }
        double[] values=new double[1300];Arrays.fill(values,200);
        need(LaneSpacing.inspect(values,12,1)==null,"flat");
        need(LaneSpacing.inspect(values,5,1)==null&&LaneSpacing.inspect(values,41,1)==null,"range");
        Arrays.fill(values,0);
        for(int i=0;i<13;i++)if(i!=6)Arrays.fill(values,100*i+20,100*i+80,100);
        need(LaneSpacing.inspect(values,12,110)==null,"weak everywhere");
        need(LaneSpacing.inspect(values,12,1).position==7,"signal");
        Arrays.fill(values,920,980,0);
        need(LaneSpacing.inspect(values,12,1)==null,"multiple gaps");
        values[12]=Double.NaN;need(LaneSpacing.inspect(values,12,0)==null,"non-finite");
        values[12]=-1;need(LaneSpacing.inspect(values,12,0)==null,"negative");
    }
    public static void main(String[] args){run();System.out.println("LaneSpacingTest OK "+checks);}
}

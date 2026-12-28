package lens;
import ij.ImagePlus;
import ij.process.*;
import java.util.Arrays;
import java.util.Random;
import static lens.WholeBlot.*;
import lens.WholeBlot.Analysis;

public final class BlotLeadTest {
    static int n;
    static void ok(boolean b,String why){n++;if(!b)throw new AssertionError(why);}
    // one isolated impulse, a horizontal mark across lanes and a vertical streak
    // must not become a new band row. Leave two lanes available for edge proposals.
    static ImagePlus image(boolean dark,boolean edge,boolean row,boolean debris,int seed){
        int sign=dark?-1:1;
        ByteProcessor ip=new ByteProcessor(384,150);
        Random rnd=new Random(seed);
        for(int y=0;y<150;y++)for(int x=0;x<384;x++){
            int lane=x/48,dx=Math.abs(x%48-24);
            int level=debris?rnd.nextInt(3)-1:0;
            if(dx<15&&Math.abs(y-46)<=4)level+=lane>=2?101:edge?3:0;
            if(dx<15&&Math.abs(y-(101+Math.abs(4-lane)))<=3&&row)level+=3;
            if(debris){
                if(y>=79&&y<84)level+=12;
                if(x==20)level+=9;
                if(x==278&&y==117)level+=109;
            }
            ip.set(x,y,130+sign*level);
        }
        return new ImagePlus("test membrane",ip);
    }
    static Analysis scan(ImagePlus input,boolean dark,int margin){
        Settings s=new Settings();s.polarity=dark?-1:1;s.minimum=margin;
        return WholeBlot.find(input,s);
    }
    public static void main(String[] args){
        for(boolean dark:new boolean[]{true,false}){
            ImagePlus im=image(dark,true,true,false,1);
            byte[] raw=((byte[])im.getProcessor().getPixels()).clone();
            Analysis a=scan(im,dark,15);
            ok(a.rows.size()==1&&a.rows.get(0).bands.size()==6,"supplement changed measurement");
            ok(a.leads.size()==2,"edge and extra row "+a.leads.size());
            int inside=0;
            for(BlotLead l:a.leads){
                ok(l.count>=5,"poor reference");
                ok(l.extension?l.replace(a)==0:l.replace(a)==-1,"wrong row");
                if(l.extension)ok(Arrays.equals(l.lanes,new int[]{1,2}),"edge indices");
                WholeBlotGrid g=new WholeBlotGrid(a,l.region,l.count,l.replace(a));
                for(int i:l.lanes)if(g.slots[i-1].suggested())inside++;
                ok(g.todo()==l.count&&g.kept()==0,"implicit acceptance");
            }
            ok(inside>=7,"did not recover weak positions");
            ok(Arrays.equals(raw,(byte[])im.getProcessor().getPixels())&&!a.rows.get(0).include,"source changed");
            ok(scan(im,dark,22).leads.isEmpty(),"ignore strict setting");
            a.rows.get(0).bands.get(0).edited=true;
            for(BlotLead q:a.leads)if(q.extension)ok(q.replace(a)==-2,"overwrote edit");
            for(int i=0;i<25;i++)ok(scan(image(dark,false,false,true,i),dark,15).leads.isEmpty(),"noise generated a proposal "+i);
        }
        System.out.println("BlotLeadTest PASS "+n);
    }
}

package lens;

import ij.process.ImageProcessor;
import java.io.*;
import java.awt.Rectangle;
import java.util.*;
import static lens.WholeBlot.*;
import lens.WholeBlot.Analysis;

/** Bounded nearest-neighbour regression of final edits relative to the original detector.
 * No source pixels, paths, absolute ROIs or identities are stored in the library. */
final class WholeBlotLearning {
    static final int CAP=384;
    static String kind(Analysis a){
        return "wb-box1-c"+a.settings.channel+"-b"+a.plane.getBitDepth()+(a.dark?"-dark":"-bright");
    }
    static final class Example {
        long key;
        // detector scale, aspect and edge profiles, then displacement and scale factors
        final double[] v=new double[8];
        void validate(){
            for(double d:v)check(Double.isFinite(d),"无效带框参数");
            check(v[0]>=0&&v[0]<24&&v[1]>=0&&v[1]<24&&v[2]>=-1&&v[2]<=1&&v[3]>=-1&&v[3]<=1&&
                Math.abs(v[4])<=.45&&Math.abs(v[5])<=.65&&v[6]>=.55&&v[6]<=1.8&&v[7]>=.5&&v[7]<=2.5,"带框调整过大，已跳过");
        }
        double distance(Example o){
            double d=0;for(int i=0;i<4;i++){
                double x=v[i]-o.v[i];d+=x*x*(i<2?1:.55);
            }
            return d;
        }
    }
    final List<Example> refs=new ArrayList<>();
    final String kind;
    WholeBlotLearning(Analysis a,byte[] bytes)throws IOException{
        kind=kind(a);
        if(bytes==null)return;
        try(DataInputStream in=new DataInputStream(new ByteArrayInputStream(bytes))){
            check(in.readInt()==0x57424631&&in.readUTF().equals(kind),"带框模型与本图不兼容");
            int count=in.readInt();check(count>=1&&count<=CAP,"带框模型计数异常");
            for(int j=0;j<count;j++){
                Example e=new Example();e.key=in.readLong();
                for(int i=0;i<e.v.length;i++)e.v[i]=in.readDouble();
                e.validate();refs.add(e);
            }
            check(in.read()==-1,"带框模型有额外内容");
        }
    }
    byte[] save()throws IOException{
        check(!refs.isEmpty(),"未学习带框");
        ByteArrayOutputStream buf=new ByteArrayOutputStream();
        try(DataOutputStream out=new DataOutputStream(buf)){
            out.writeInt(0x57424631);out.writeUTF(kind);out.writeInt(refs.size());
            for(Example e:refs){out.writeLong(e.key);for(double x:e.v)out.writeDouble(x);}
        }
        return buf.toByteArray();
    }
    static Example feature(Analysis a,Rectangle box){
        Example e=new Example();
        ImageProcessor ip=a.plane.getProcessor();
        // Sample only inside the original detection. Fingerprint identifies repeat edits.
        long key=31L*(31L*box.x+box.y)*31+box.width;key=31*key+box.height;
        double[][] sums=new double[2][9];double lo=Double.POSITIVE_INFINITY,hi=Double.NEGATIVE_INFINITY;
        for(int y=0;y<9;y++)for(int x=0;x<9;x++){
            float f=ip.getf(box.x+(int)((x+.5)*box.width/9),box.y+(int)((y+.5)*box.height/9));
            double v=a.dark?-f:f;
            key=(key^Float.floatToIntBits(f))*1099511628211L;
            lo=Math.min(lo,v);hi=Math.max(hi,v);
            sums[0][x]+=v;sums[1][y]+=v;
        }
        e.key=key;e.v[0]=Math.log(box.width);e.v[1]=Math.log(box.height);
        for(int j=0;j<2;j++){
            double[] p=sums[j];
            double edge=(p[0]+p[1]+p[7]+p[8])*.25,mid=(p[3]+p[4]+p[5])/3.;
            e.v[j+2]=hi>lo?Math.max(-1,Math.min(1,(mid-edge)/(9*(hi-lo)))):0;
        }
        return e;
    }
    static final class Counts {
        int changed,skipped,repeat;
    }
    Counts learn(Analysis a,int row){
        check(kind.equals(kind(a)),"请按位深、通道和极性选择模型");
        Counts count=new Counts();
        for(Band b:a.rows.get(row).bands){
            if(!b.edited)continue;
            Rectangle u=b.detected,r=b.rect;
            if(u==null||u.equals(r)&&!b.override||!WholeBlotLayout.clear(a,r,b)){count.skipped++;continue;}
            Example e=feature(a,u);
            e.v[4]=(r.getCenterX()-u.getCenterX())/u.width;
            e.v[5]=(r.getCenterY()-u.getCenterY())/u.height;
            e.v[6]=(double)r.width/u.width;e.v[7]=(double)r.height/u.height;
            try{e.validate();}catch(IllegalArgumentException ex){count.skipped++;continue;}
            Example prev=null;for(Example old:refs)if(old.key==e.key){prev=old;break;}
            if(prev!=null&&Arrays.equals(prev.v,e.v)){count.repeat++;continue;}
            if(prev!=null)refs.remove(prev);
            if(refs.size()>=CAP)refs.remove(0);
            refs.add(e);count.changed++;
        }
        return count;
    }
    private Rectangle predict(Analysis a,Rectangle r){
        Example q=feature(a,r);
        List<Example> near=new ArrayList<>();
        for(Example e:refs)if(e.distance(q)<=.82)near.add(e);
        if(near.isEmpty())return null;
        near.sort(Comparator.comparingDouble(e->e.distance(q)));
        int n=Math.min(7,near.size());
        double[] correction=new double[4];double weights=0;
        for(int i=0;i<n;i++){
            Example e=near.get(i);double weight=1/(.08+q.distance(e));weights+=weight;
            for(int k=0;k<4;k++)correction[k]+=weight*e.v[k+4];
        }
        for(int j=0;j<4;j++)correction[j]/=weights;
        int w=(int)Math.round(r.width*correction[2]),h=(int)Math.round(r.height*correction[3]);
        if(w<2||h<2)return null;
        int x=(int)Math.round(r.getCenterX()+r.width*correction[0]-.5*w);
        int y=(int)Math.round(r.getCenterY()+r.height*correction[1]-.5*h);
        return new Rectangle(x,y,w,h);
    }
    static final class Preview {
        final int row;
        final Map<Band,Rectangle> boxes=new LinkedHashMap<>();
        int blocked,unchanged;
        Preview(int row){this.row=row;}
        WholeBlotQuant.Item trial(Analysis a,int lane){
            Analysis temp=new Analysis(a.plane,a.settings,a.dark);
            temp.rows.addAll(a.snapshot());
            for(int i=0;i<a.rows.get(row).bands.size();i++){
                Rectangle dest=boxes.get(a.rows.get(row).bands.get(i));
                if(dest!=null)temp.rows.get(row).bands.get(i).rect=new Rectangle(dest);
            }
            return WholeBlotQuant.measure(temp,row,lane);
        }
        void apply(Analysis a){
            check(!boxes.isEmpty(),"未找到可应用的带框建议");
            for(Band b:boxes.keySet())check(a.rows.get(row).bands.contains(b)&&!b.edited&&b.background==null,"带框已修改，请重试");
            for(Map.Entry<Band,Rectangle> e:boxes.entrySet()){
                e.getKey().rect=new Rectangle(e.getValue());e.getKey().personal=true;
            }
            a.rows.get(row).sort();for(Row r:a.rows)r.include=false;
        }
    }
    Preview preview(Analysis a,int row){
        check(kind.equals(kind(a)),"带框模型不兼容");
        Preview p=new Preview(row);
        for(Band b:a.rows.get(row).bands){
            if(b.detected==null||b.edited||b.background!=null||b.personal){p.blocked++;continue;}
            Rectangle r=predict(a,b.detected);
            if(r==null||b.gridLane>0&&a.rows.get(row).gridLaneOf(r)!=b.gridLane||!WholeBlotLayout.inside(a,r)||!WholeBlotLayout.clear(a,r,b)||
               p.boxes.values().stream().anyMatch(x->x.intersects(r))){p.blocked++;continue;}
            if(r.equals(b.rect)){p.unchanged++;continue;}
            p.boxes.put(b,r);
        }
        return p;
    }
}

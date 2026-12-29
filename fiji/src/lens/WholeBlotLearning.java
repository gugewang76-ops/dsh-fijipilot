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
        int changed,skipped,repeat,accepted,kept,adjusted;
        String detail(){return "采纳 "+accepted+"，保留原框 "+kept+"，改画 "+adjusted;}
    }
    Counts learn(Analysis a,int row){
        check(kind.equals(kind(a)),"请按位深、通道和极性选择模型");
        check(!a.rows.get(row).doublet(),"双带合框不能用于学习单带框");
        Counts count=new Counts();
        for(Band b:a.rows.get(row).bands){
            if(!b.edited&&b.choice==Band.Choice.NONE)continue;
            Rectangle u=b.detected,r=b.rect;
            if(u==null||u.equals(r)&&!b.override&&b.choice!=Band.Choice.KEEP||!WholeBlotLayout.clear(a,r,b)){count.skipped++;continue;}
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
            if(b.choice==Band.Choice.ACCEPT)count.accepted++;
            else if(b.choice==Band.Choice.KEEP)count.kept++;
            else count.adjusted++;
        }
        return count;
    }
    private Rectangle predict(Analysis a,Rectangle r){
        Example q=feature(a,r);
        List<Example> near=new ArrayList<>();
        for(Example e:refs){
            // Replaying an explicitly reviewed detection must honour the last decision,
            // including an instruction to keep the detector geometry.
            if(q.key==e.key&&e.distance(q)==0)return geometry(r,e.v[4],e.v[5],e.v[6],e.v[7]);
            if(e.distance(q)<=.82)near.add(e);
        }
        if(near.isEmpty())return null;
        near.sort(Comparator.comparingDouble(e->e.distance(q)));
        int n=Math.min(7,near.size());
        double[] correction=new double[4];double weights=0;
        for(int i=0;i<n;i++){
            Example e=near.get(i);double weight=1/(.08+q.distance(e));weights+=weight;
            for(int k=0;k<4;k++)correction[k]+=weight*e.v[k+4];
        }
        for(int j=0;j<4;j++)correction[j]/=weights;
        // Conflicting displacement examples should not be averaged into a third,
        // unsupported suggestion. Only abstain when there are opposing corrections.
        if(n>=2)for(int k=0;k<4;k++){
            double negative=0,positive=0;
            for(int i=0;i<n;i++){
                Example e=near.get(i);double delta=e.v[k+4]-(k<2?0:1);
                double wt=1/(.08+q.distance(e));
                if(delta<-.075)negative+=wt;if(delta>.075)positive+=wt;
            }
            if(Math.min(negative,positive)>.23*weights)return null;
        }
        return geometry(r,correction[0],correction[1],correction[2],correction[3]);
    }
    private static Rectangle geometry(Rectangle r,double dx,double dy,double sx,double sy){
        int w=(int)Math.round(r.width*sx),h=(int)Math.round(r.height*sy);
        if(w<2||h<2)return null;
        int x=(int)Math.round(r.getCenterX()+r.width*dx-.5*w);
        int y=(int)Math.round(r.getCenterY()+r.height*dy-.5*h);
        return new Rectangle(x,y,w,h);
    }
    static final class Preview {
        final int row;
        final Map<Band,Rectangle> boxes=new LinkedHashMap<>();
        int blocked,unchanged;
        Preview(int row){this.row=row;}
        WholeBlotQuant.Item trial(Analysis a,int lane){return trial(a,lane,false);}
        WholeBlotQuant.Item trial(Analysis a,int lane,boolean only){
            check(row>=0&&row<a.rows.size()&&lane>=0&&lane<a.rows.get(row).bands.size(),"请重新选择本排泳道");
            Analysis temp=new Analysis(a.plane,a.settings,a.dark);
            temp.rows.addAll(a.snapshot());
            for(int i=0;i<a.rows.get(row).bands.size();i++){
                Rectangle dest=boxes.get(a.rows.get(row).bands.get(i));
                if(dest!=null&&(!only||lane==i))temp.rows.get(row).bands.get(i).rect=new Rectangle(dest);
            }
            return WholeBlotQuant.measure(temp,row,lane);
        }
        private void validate(Analysis a,Band b){
            check(row>=0&&row<a.rows.size()&&a.rows.get(row).bands.contains(b)&&boxes.containsKey(b)
                &&b.choice==Band.Choice.NONE&&!b.edited&&!b.personal&&b.background==null
                &&b.detected!=null&&b.rect.equals(b.detected),"该道没有可用的个人建议，请重新预览");
            Rectangle dest=boxes.get(b);Row target=a.rows.get(row);
            check((b.gridLane==0||target.gridLaneOf(dest)==b.gridLane&&!target.excluded.get(b.gridLane))
                &&WholeBlotLayout.inside(a,dest)&&WholeBlotLayout.clear(a,dest,b),"建议已越界、跨道或有重叠，请手动核对");
        }
        void decide(Analysis a,Band b,boolean accept){
            validate(a,b);
            if(accept){
                b.rect=new Rectangle(boxes.get(b));b.personal=true;b.choice=Band.Choice.ACCEPT;
                a.rows.get(row).sort();
                for(Row r:a.rows)r.include=false;
            }else b.choice=Band.Choice.KEEP;
        }
        void apply(Analysis a){
            check(!boxes.isEmpty(),"未找到可应用的带框建议");
            for(Band b:boxes.keySet())validate(a,b);
            for(Map.Entry<Band,Rectangle> e:boxes.entrySet()){
                e.getKey().rect=new Rectangle(e.getValue());e.getKey().personal=true;
            }
            a.rows.get(row).sort();for(Row r:a.rows)r.include=false;
        }
    }
    Preview preview(Analysis a,int row){
        check(kind.equals(kind(a)),"带框模型不兼容");
        check(!a.rows.get(row).doublet(),"单带框经验不应用到双带合框");
        Preview p=new Preview(row);
        for(Band b:a.rows.get(row).bands){
            if(b.detected==null||b.edited||b.background!=null||b.personal||b.choice!=Band.Choice.NONE){p.blocked++;continue;}
            Rectangle r=predict(a,b.detected);
            if(r==null||b.gridLane>0&&a.rows.get(row).gridLaneOf(r)!=b.gridLane||!WholeBlotLayout.inside(a,r)||!WholeBlotLayout.clear(a,r,b)||
               p.boxes.values().stream().anyMatch(x->x.intersects(r))){p.blocked++;continue;}
            if(r.equals(b.rect)){p.unchanged++;continue;}
            p.boxes.put(b,r);
        }
        return p;
    }
}

package lens;

import ij.IJ;
import ij.ImagePlus;
import ij.process.ByteProcessor;
import java.awt.Rectangle;
import java.nio.file.*;
import java.util.*;

/** Optional positioning audit. The paper rectangles are measurement
 * locations, not labels for positivity. Never choose a detector by the
 * measured value or pass the rectangles to the detector. */
public final class BandValidation {
    static final String[] TYPES={"separated","padded","sloped","touching","faint","paired","noise","blank"};
    static final class Stats {
        int fields,all,found,expected,correct,extras,fit,weak,hints,hintHits;
        double totalIoU;
        int dividers,after,countAfter;
        void measure(Analysis a,List<Rectangle> ref){
            int before=correct;
            add(a,ref);
            if(a.dividers.isEmpty()){
                after+=correct-before;countAfter+=BandEdits.count(a);return;
            }
            // Counterfactual only. Auto-accepting suggestions is not a
            // feature of the product. Nothing is written back to the image.
            Analysis trial=a.fork();int n=BandEdits.count(trial);
            for(int k=n-1;k>=0;k--){
                int[] cuts=a.dividers.get(k);
                if(cuts!=null){BandEdits.split(trial,k,cuts);dividers++;}
            }
            Stats edited=new Stats();edited.add(trial,ref);
            after+=edited.correct;countAfter+=BandEdits.count(trial);
        }
        void add(Analysis a,List<Rectangle> ref){
            fields++;int n=BandEdits.count(a);found+=n;expected+=ref.size();hints+=a.gaps.size();
            BitSet seen=new BitSet();int hits=0;
            for(int j=0;j<n+a.gaps.size();j++){
                Rectangle b=j<n?a.regions.get(j).getBounds():a.gaps.get(j-n);
                boolean assigned=false;
                for(int k=0;k<ref.size();k++){
                    Rectangle r=ref.get(k);if(seen.get(k)||!r.contains(b.getCenterX(),b.getCenterY()))continue;
                    seen.set(k);assigned=true;
                    if(j<n){
                        correct++;hits++;
                        Rectangle cross=b.intersection(r);
                        double intersection=(double)cross.width*cross.height;
                        double overlap=intersection/(r.width*(double)r.height+b.width*(double)b.height-intersection);
                        totalIoU+=overlap;
                        if(overlap>=.50)fit++;
                        if(b.contains(r.getCenterX(),r.getCenterY()))weak++;
                    }else hintHits++;
                    break;
                }
                if(!assigned&&j<n)extras++;
            }
            if(hits==n&&n==ref.size())all++;
        }
        String summary(String name){
            return String.format(Locale.ROOT,"%s,%d,%d,%d,%d,%d,%d,%d,%d,%d,%d,%d,%.4f,%d,%d,%d",name,fields,all,expected,
                found,correct,extras,fit,weak,hints,hintHits,expected-correct-hintHits,correct==0?0:totalIoU/correct,dividers,countAfter,after);
        }
    }
    // Broad shoulders, asymmetric exposure, wavy rows, unequal spacings
    // and fractional centres. Geometry is independent of the strip unit test.
    static ImagePlus generate(int kind,int index,List<Rectangle> ref){
        Random rng=new Random(600001L+index*421+kind*14567);
        int n=5+rng.nextInt(7),pitch=rng.nextInt(30)+35;
        int w=n*pitch+(kind==1?520:109),h=kind==1?606:kind==5?262:160+rng.nextInt(40);
        int x0=kind==1?70+rng.nextInt(368):22+rng.nextInt(58);
        boolean bright=index%2==1;
        double theta=kind==2?(index%4<2?1:-1)*(.044+.073*rng.nextDouble()):0;
        double[] val=new double[w*h];
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            double slope=12*Math.sin((x+y*.6)/73.)+5*Math.cos(y/64.)+x*18./w;
            val[y*w+x]=kind==7?0:slope+(kind==6?9:3.1)*rng.nextGaussian();
        }
        if(kind<6)for(int row=0;row<(kind==5?2:1);row++)for(int l=0;l<n;l++){
            double center=x0+(l+.5)*pitch+4*(rng.nextDouble()-.5);
            double cy=(kind==5?75+row*114:h*.5)+Math.sin(l*.8)*3+(center-w*.5)*theta+3*(rng.nextDouble()-.5);
            double width=pitch*((kind==3?.85:.55)+.155*rng.nextDouble()),height=7.5+3.3*rng.nextDouble();
            double amplitude=kind==4&&(l==1||l==3)?4+12*rng.nextDouble():44+125*rng.nextDouble();
            ref.add(new Rectangle((int)Math.round(center-width*.5),(int)Math.round(cy-height*.5),
                   (int)Math.round(width),(int)Math.round(height)));
            for(int y=Math.max(0,(int)cy-28);y<Math.min(h,cy+28);y++)
                for(int x=Math.max(0,(int)(center-width));x<Math.min(w,center+width);x++){
                    double u=(x-center)/width,v=(y-cy-theta*(x-center)-1.4*Math.sin(4*u+.4))/(height*.38);
                    double signal=amplitude*(1+.21*u)*Math.exp(-.48*v*v)/(1+Math.exp((Math.abs(u)-.48)*21));
                    val[y*w+x]+=signal;
                }
        }
        ByteProcessor ip=new ByteProcessor(w,h);
        for(int i=0;i<val.length;i++){
            int value=(int)Math.round(Math.max(0,Math.min(255,24+val[i])));
            ip.set(i,bright?value:255-value);
        }
        return new ImagePlus("generated",ip);
    }
    static void measured(Path dir)throws Exception{
        List<String> lines=Files.readAllLines(dir.resolve("positions.csv"));Stats s=new Stats();
        int raw=0,valid=0,shorter=0,extreme=0,nonpositive=0;
        for(int i=1;i<=14;i++){
            String id=String.format(Locale.ROOT,"M%02d",i);
            ImagePlus im=IJ.openImage(dir.resolve("TIFF/"+id+".tif").toString());
            if(im==null)throw new IllegalArgumentException("Missing "+id);
            Analysis a=HorizontalBandsTest.make(im);
            List<Rectangle> ref=new ArrayList<>();
            for(String line:lines)if(line.startsWith(id+",row,")){
                String[] v=line.split(",");
                ref.add(new Rectangle(Integer.parseInt(v[7]),Integer.parseInt(v[8]),Integer.parseInt(v[9]),Integer.parseInt(v[10])));
            }
            if(ref.size()!=12)throw new IllegalArgumentException("Expected 12 reference locations in "+id);
            s.measure(a,ref);
            if(a.p.rows!=1||!a.p.dark||im.getBitDepth()!=8)throw new AssertionError("WB_01 plane or layout "+id);
            int n=BandEdits.count(a);
            for(int k=0;k<n;k++){
                Rectangle b=a.regions.get(k).getBounds(),bg=a.regions.get(k+n).getBounds();
                double sum=HorizontalBandsTest.total(im.getProcessor(),b);
                double base=HorizontalBandsTest.total(im.getProcessor(),bg)/(bg.width*bg.height);
                Map<String,String> row=a.result.rows.get(k);
                if(sum!=Double.parseDouble(row.get("targetRawSum"))||
                   Math.abs(base-Double.parseDouble(row.get("targetBackground")))>1e-6)
                    throw new AssertionError("raw or background "+id);
                raw++;
                if(row.get("targetNet").isEmpty())continue;
                double net=base*b.width*b.height-sum;
                if(b.intersects(bg)||Math.abs(net-Double.parseDouble(row.get("targetNet")))>1e-4)
                    throw new AssertionError("net "+id);
                valid++;if(bg.height<b.height)shorter++;if(net<=0)nonpositive++;
                if(row.get("status").contains("极值"))extreme++;
            }
        }
        System.err.println("raw="+raw+" net="+valid+" short="+shorter+" extreme="+extreme+" nonpositive="+nonpositive);
        System.out.println(s.summary("WB_01"));
    }
    public static void main(String[] args)throws Exception{
        System.out.println("set,fields,allCentres,reference,boxes,matched,extra,iou50,bothCentres,hints,hintMatch,uncovered,avgMatchedIoU,splitProposals,simulatedBoxes,simulatedMatches");
        if(args.length>0&&!"-".equals(args[0]))measured(Paths.get(args[0]));
        int start=args.length>1?Integer.parseInt(args[1]):0;
        int count=args.length>2?Integer.parseInt(args[2]):32;
        for(int k=0;k<TYPES.length;k++){
            Stats s=new Stats();
            for(int i=start;i<start+count;i++){
                List<Rectangle> reference=new ArrayList<>();
                s.measure(HorizontalBandsTest.make(generate(k,i,reference)),reference);
            }
            System.out.println(s.summary(TYPES[k]));
        }
    }
}

package lens;

import ij.ImagePlus;
import ij.process.*;
import java.util.*;
import java.awt.Rectangle;
import static lens.WholeBlot.*;
import lens.WholeBlot.Analysis;

/** Blind to any data files. Tests both polarities and protects the working sheet. */
public final class BlotFixTest {
    static int n;
    static void ok(boolean b,String message){if(!b)throw new AssertionError(message);n++;}
    static void blocked(Runnable action){
        try{action.run();throw new AssertionError("unsafe action");}
        catch(IllegalArgumentException expected){n++;}
    }
    static Analysis layout(){
        ImagePlus plane=BlotLeadTest.image(true,true,true,false,1);
        Analysis a=new Analysis(plane,new Settings(),true);
        Row r=new Row();
        r.bands.add(new Band(new Rectangle(102,34,36,24),false));
        r.bands.add(new Band(new Rectangle(152,34,36,24),false));
        a.rows.add(r);
        a.spots.add(new BlotWatch.Spot(new Rectangle(105,42,30,9),.7));
        a.spots.add(new BlotWatch.Spot(new Rectangle(105,99,30,9),.4));
        a.spots.add(new BlotWatch.Spot(new Rectangle(115,42,60,9),.3));
        return a;
    }
    static void checkLayout(){
        Analysis a=layout();Row first=a.rows.get(0);Band b=first.bands.get(0);
        Rectangle previous=new Rectangle(b.rect),p=a.spots.get(0).rect,u=a.spots.get(1).rect;
        List<Row> undo=a.snapshot();
        BlotFix preview=new BlotFix(a,0,p);
        ok(preview.replaces&&b.rect.equals(previous)&&!b.edited&&a.rows.size()==1,"preview mutated");
        ok(preview.sample.raw==29*9*29+9*130,"raw trial");
        ok(preview.priorNet()==WholeBlotQuant.measure(a,0,0).net,"prior band");
        ok(WholeBlotPanel.spotChange(290589,120370).contains("-58.6%"),"trial change");
        ok(WholeBlotPanel.spotChange(0,120370).isEmpty()&&WholeBlotPanel.spotChange(-3,45).isEmpty()
            &&WholeBlotPanel.spotChange(Double.NaN,1).isEmpty()&&WholeBlotPanel.spotChange(20,-8).contains("非正"),"unstable percent");
        blocked(()->new BlotFix(a,2,a.spots.get(2).rect));
        blocked(()->new BlotFix(a,0,new Rectangle(115,43,12,4)));
        check(b.rect.equals(previous)&&!BlotFix.applied(a,0),"reject tiny inner fragment");
        blocked(()->new BlotFix(a,0,new Rectangle(120,41,36,10)));
        blocked(()->new BlotFix(a,0,u));
        first.include=true;blocked(preview::commit);first.include=false;
        first.gridArea=new Rectangle(96,28,98,91);
        blocked(()->new BlotFix(a,1,u));first.gridArea=null;
        b.setBackground(u,null);blocked(preview::commit);blocked(()->new BlotFix(a,1,u));b.setBackground(null,null);
        b.personal=true;blocked(preview::commit);b.personal=false;
        b.edited=true;blocked(preview::commit);b.edited=false;
        preview.commit();
        ok(BlotFix.applied(a,0)&&first.bands.get(0).rect.equals(p)&&first.bands.size()==2,"wrong lane");
        blocked(preview::commit);
        ok(WholeBlotQuant.measure(a,0,0).net==preview.sample.net,"net after adoption");
        first.include=true;
        BlotFix add=new BlotFix(a,1,u);
        ok(!add.replaces&&first.include&&a.rows.size()==1,"addition mutated");
        add.commit();ok(!first.include&&a.rows.size()==2&&!a.rows.get(1).include&&a.rows.get(1).manual,"auto approval");
        ok(BlotFix.open(a,new BitSet()).cardinality()==1,"adopted again");
        a.rows.clear();a.rows.addAll(undo);
        ok(BlotFix.open(a,new BitSet()).cardinality()==3&&a.rows.get(0).bands.get(0).rect.equals(previous),"undo");
    }
    static void control(){
        for(boolean dark:new boolean[]{true,false}){
            ImagePlus im=BlotLeadTest.image(dark,true,true,false,1);
            byte[] raw=((byte[])im.getProcessor().getPixels()).clone();
            Analysis a=BlotWatch.prepare(BlotLeadTest.scan(im,dark,15));
            ok(a.rows.size()==1&&a.rows.get(0).bands.size()==6&&!a.rows.get(0).include,"automatic mutation");
            int supported=0;
            for(BlotWatch.Spot v:a.spots){
                a.validate(v.rect);
                ok(v.peers>=2,"unsupported isolated spot");
                if(v.rect.getCenterY()>90&&v.rect.getCenterY()<115)supported++;
            }
            ok(supported>=3&&a.spots.size()<=28,"missed faint row "+a.spots.size()+" / "+supported);
            ok(Arrays.equals(raw,(byte[])im.getProcessor().getPixels()),"raw image changed");
            ok(a.panel==null,"false page");
            for(int j=0;j<7;j++){
                Random rnd=new Random(2+j);
                ByteProcessor p=new ByteProcessor(360,257);
                for(int i=0;i<p.getPixelCount();i++){
                    int x=i%360,y=i/360;
                    int v=j==0?100:j==1?50+x/3:j==2?rnd.nextInt(255):
                        j==3?y>110&&y<126&&x%89>2?21:162:
                        j==4?x%77<6?33:245:j==5&&Math.abs(y-126-.05*x)<4?49:159;
                    p.set(i,dark?v:255-v);
                }
                Analysis blank=BlotWatch.prepare(BlotLeadTest.scan(new ImagePlus("control",p),dark,15));
                ok(blank.spots.isEmpty(),"false clue "+j);
            }
        }
    }
    static void page(){
        ByteProcessor ip=new ByteProcessor(520,410);
        for(int y=0;y<410;y++)for(int x=0;x<520;x++){
            boolean panel=x>120&&x<487&&y>115&&y<377;
            boolean print=x<98&&x>30&&x%17<7&&y>45&&y<360&&y%20<12||y==26&&x>159&&x<450;
            ip.set(x,y,panel?(x>162&&x<420&&x%50<34&&Math.abs(y-226)<6?28:218):print?10:255);
        }
        Analysis a=BlotWatch.prepare(BlotLeadTest.scan(new ImagePlus("panel",ip),true,15));
        ok(a.panel!=null&&a.panel.contains(220,224)&&!a.panel.contains(82,99),"caption");
        ok(!a.rows.isEmpty(),"lost panel");
        for(Row r:a.rows)for(Band b:r.bands)ok(a.panel.contains(b.rect.getCenterX(),b.rect.getCenterY()),"caption band");
        for(BlotWatch.Spot p:a.spots)ok(a.panel.contains(p.rect),"caption clue");
    }
    public static void main(String[] args){
        control();page();checkLayout();System.out.println("BlotFixTest PASS "+n);
    }
}

package lens;
import java.awt.Rectangle;
import java.nio.file.*;
import java.util.*;
import static lens.WholeBlot.*;
import lens.WholeBlot.Analysis;

public class WholeBlotLearningTest {
    private static int checks;
    static void ok(boolean cond,String message){
        if(!cond)throw new AssertionError(message);checks++;
    }
    public static void main(String[] args)throws Exception{
        Analysis a=find(WholeBlotTest.synthetic(307,true),new Settings());
        WholeBlotLayout map=new WholeBlotLayout(a,0);
        ok(map.gaps.isEmpty()&&map.agreed==8&&Math.abs(map.pitch-80)<1,"paired rails");
        Band removed=a.rows.get(0).bands.remove(3);
        map=new WholeBlotLayout(a,0);
        ok(map.gaps.size()==1&&map.gaps.get(0).support==1&&map.gaps.get(0).rect.contains(removed.rect.getCenterX(),removed.rect.getCenterY()),"missing internal");
        a.rows.get(0).bands.add(3,removed);
        a.rows.get(1).bands.remove(7);
        map=new WholeBlotLayout(a,1);
        ok(map.gaps.size()==1&&map.gaps.get(0).left==7,"end supported");
        WholeBlotLearning model=new WholeBlotLearning(a,null);
        Row first=a.rows.get(0);Band b=first.bands.get(0);
        Rectangle edit=new Rectangle(b.rect);edit.grow(-3,1);edit.translate(1,-1);
        first.bands.set(0,b.adjust(edit));
        ok(model.learn(a,0).changed==1&&model.refs.size()==1,"edit");
        ok(model.learn(a,0).repeat==1,"duplicate");
        WholeBlotLearning copy=new WholeBlotLearning(a,model.save());
        ok(Arrays.equals(model.save(),copy.save()),"serialization");
        Analysis q=find(WholeBlotTest.synthetic(308,true),new Settings());
        Row target=q.rows.get(0);Band sample=target.bands.get(2);
        target.include=true;sample.background=new Rectangle(5,5,10,10);
        WholeBlotLearning.Preview p=copy.preview(q,0);
        ok(p.boxes.size()==7&&!p.boxes.containsKey(sample),"preserve hand BG");
        ok(target.bands.get(0).rect.equals(b.rect)&&target.include,"preview only");
        double trial=p.trial(q,0).net;
        ok(target.bands.get(0).rect.equals(b.rect),"trial non-mutating");
        p.apply(q);
        ok(WholeBlotQuant.measure(q,0,0).net==trial,"trial net matches final");
        ok(!target.include&&target.bands.get(0).rect.equals(edit)&&target.bands.get(0).personal,"apply");
        ok(copy.learn(q,0).changed==0,"predictions are not labels");
        ok(copy.preview(q,0).boxes.isEmpty(),"no stacked corrections");
        Band corrected=target.bands.get(0);Rectangle second=new Rectangle(edit);second.grow(1,0);
        target.bands.set(0,corrected.adjust(second));
        ok(copy.learn(q,0).changed==1&&target.bands.get(0).detected.equals(b.rect),"further hand correction");
        ok(!target.bands.get(0).personal,"manual takes precedence");
        Band reset=target.bands.get(1);
        target.bands.set(1,reset.adjust(reset.detected));
        ok(copy.learn(q,0).changed==1,"explicit return to detector geometry");
        Analysis per=find(WholeBlotTest.synthetic(311,true),new Settings());
        WholeBlotLearning example=new WholeBlotLearning(per,model.save());
        WholeBlotLearning.Preview firstPreview=example.preview(per,0);
        Row manual=per.rows.get(0);manual.include=true;
        Band unchanged=manual.bands.get(0),applied=manual.bands.get(1),left=manual.bands.get(2);
        double baseValue=WholeBlotQuant.measure(per,0,0).net;
        firstPreview.decide(per,unchanged,false);
        ok(unchanged.choice==Band.Choice.KEEP&&unchanged.rect.equals(unchanged.detected)&&manual.include,"retained detector");
        ok(baseValue==WholeBlotQuant.measure(per,0,0).net,"retained integral");
        ok(unchanged.copy().choice==Band.Choice.KEEP,"undo snapshot");
        try{firstPreview.decide(per,unchanged,true);throw new AssertionError("consumed twice");}catch(IllegalArgumentException expected){checks++;}
        double isolated=firstPreview.trial(per,1,true).net;
        firstPreview.decide(per,applied,true);
        ok(WholeBlotQuant.measure(per,0,1).net==isolated&&!manual.include&&applied.choice==Band.Choice.ACCEPT,"isolated trial");
        ok(!left.personal&&!left.edited&&left.choice==Band.Choice.NONE,"neighbour did not change");
        WholeBlotLearning.Preview remaining=example.preview(per,0);
        ok(!remaining.boxes.containsKey(applied)&&!remaining.boxes.containsKey(unchanged),"cannot stack");
        remaining.apply(per);
        WholeBlotLearning.Counts vote=example.learn(per,0);
        ok(vote.accepted==1&&vote.kept==1&&vote.adjusted==0&&vote.changed==2,"bulk application never trains");
        ok(example.learn(per,0).repeat==2,"repeated decision");
        WholeBlotLearning reread=new WholeBlotLearning(per,example.save());
        Analysis revisit=find(WholeBlotTest.synthetic(311,true),new Settings());
        WholeBlotLearning.Preview replay=reread.preview(revisit,0);
        ok(!replay.boxes.containsKey(revisit.rows.get(0).bands.get(0)),"honour rejected shift");
        ok(applied.rect.equals(replay.boxes.get(revisit.rows.get(0).bands.get(1))),"honour confirmed shift");
        Band manualReplacement=applied.adjust(applied.detected);manual.bands.set(1,manualReplacement);
        ok(example.learn(per,0).kept==1&&example.refs.size()==3,"change mind once");
        WholeBlotLearning oscillate=new WholeBlotLearning(per,null);
        for(int j=0;j<2;j++){
            WholeBlotLearning.Example e=WholeBlotLearning.feature(per,unchanged.detected);
            e.key+=j+1;e.v[4]=0;e.v[5]=j==0?.31:-.19;e.v[6]=e.v[7]=1;
            oscillate.refs.add(e);
        }
        ok(!oscillate.preview(revisit,0).boxes.containsKey(revisit.rows.get(0).bands.get(0)),"opposing examples must abstain");
        Analysis wrong=find(WholeBlotTest.synthetic(301,false),new Settings());
        try{new WholeBlotLearning(wrong,model.save());throw new AssertionError("wrong polarity");}
        catch(IllegalArgumentException expected){checks++;}
        Path tmp=Files.createTempDirectory(Paths.get(args.length==0?System.getProperty("user.home"):args[0]),"wb-model-");
        target.include=true;
        Path out=WholeBlotStore.export(tmp,q,"source",1,1,Collections.emptyList());
        String data=new String(Files.readAllBytes(out.resolve("layout.csv")),java.nio.charset.StandardCharsets.UTF_8);
        ok(data.contains("detectorBox")&&data.contains("personal")&&data.contains("manual"),"geometry export");
        PersonalLibrary lib=new PersonalLibrary(tmp.resolve("library"));
        lib.select("WB-A");lib.save(model.kind,null,model.save(),"1");
        lib.select("WB-B");ok(lib.read(model.kind)==null,"isolation");
        lib.select("WB-A");lib.save(copy.kind,model.save(),copy.save(),"2");
        lib.rollback(copy.kind);ok(Arrays.equals(lib.read(model.kind),model.save()),"rollback");
        System.out.println("WholeBlotLearningTest passed "+checks+" checks");
    }
}

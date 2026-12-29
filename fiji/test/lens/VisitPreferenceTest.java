package lens;

import java.io.*;
import java.util.*;
import static lens.BoundaryAdvisor.Hint;
import static lens.ExperimentTest.*;

public final class VisitPreferenceTest {
    static Hint make(int row,boolean useful){
        Hint h=GroupReviewTest.example((row&1)==0,row,useful);
        h.visual=useful?.55:.65;h.order=useful?.605:.644;
        h.prompt=useful?"备查 · 测试":"优先 · 测试";
        h.deferred=useful;
        h.evidence=new double[80];h.evidence[27]=useful?.29:.83;
        h.sample=VisitPreference.Input.from(h,VisitPreference.CULTURE,h.order,useful?.3:.18);
        return h;
    }
    static VisitPreference history(ReviewProfile r){return r.compare(VisitPreference.CULTURE);}
    static byte[] train()throws Exception{
        InstanceLearner lib=InstanceLearner.forField(null,InstanceLearnerTest.scene(30,false));
        ReviewProfile r=lib.reviews;
        for(int j=1;j<=10;j++){
            r.add(make(j,true),(j%2)+1,j);
            r.add(make(j,false),0,j);
        }
        return lib.pack();
    }
    static List<Hint> propose(VisitPreference pref,boolean protect,boolean veto){
        Hint a=make(17,false),b=make(17,true);if(protect)a.visual=.80;if(veto)b.veto=true;
        List<Hint> data=new ArrayList<>(Arrays.asList(a,b));
        VisitOrder.attach(data,pref);return data;
    }
    public static void main(String[] args)throws Exception{
        tests=0;
        ReviewProfile good=new ReviewProfile(),one=new ReviewProfile(),reverse=new ReviewProfile(),positive=new ReviewProfile();
        for(int j=1;j<=10;j++){
            for(boolean edit:new boolean[]{true,false}){
                Hint q=make(j,edit);int choice=edit?(j%2)+1:0;
                good.add(q,choice,j);one.add(q,choice,1);
                reverse.add(q,(j%2==1)==edit?1:0,j);
                positive.add(q,1,j);
            }
            if(j<5)check(!history(good).active(),"early fit");
        }
        VisitPreference pref=history(good);
        check(pref.active()&&pref.pairs==10&&pref.wins==10&&pref.losses==0&&pref.mixed==10,"withheld comparisons");
        check(pref.accepted==5&&pref.redrawn==5&&pref.rejected==10,"decision types");
        check(pref.adjustment(make(50,true).sample)>0&&pref.adjustment(make(50,false).sample)<0,"wrong direction");
        check(good.compare(VisitPreference.TISSUE).examples()==0,"mixed experiments");
        check(!history(reverse).active()&&!history(one).active()&&!history(positive).active(),"unsupported transfer");
        for(ReviewProfile p:Arrays.asList(reverse,one,positive)){
            List<Hint> list=propose(history(p),false,false);
            check(!list.get(0).deferred&&list.get(1).deferred&&VisitOrder.changes(list)==0,"inactive movement");
        }
        List<Hint> list=propose(pref,false,false);
        check(VisitOrder.changes(list)==2&&list.get(0).place.before==2&&!list.get(0).deferred,"promotion");
        check(list.get(1).deferred&&list.get(1).place.before==1,"backup count");
        check(list.get(0).prompt.startsWith("优先")&&list.get(1).prompt.startsWith("备查"),"caption");
        check(Analysis.decision("accept",list.get(0)).contains("context_and_preference_order"),"trace");
        check(VisitOrder.changes(propose(pref,true,false))==0,"strong visual protection");
        check(VisitOrder.changes(propose(pref,false,true))==0,"prior veto");
        List<Hint> reserve=Arrays.asList(make(19,true),make(20,true));
        VisitOrder.attach(reserve,pref);check(reserve.stream().allMatch(q->q.deferred),"priority invented");
        byte[] buf=train();
        check(buf[3]=='7',"version");
        check(InstanceLearner.describe(buf).contains("历史对照通过"),"missing report");
        Analysis a=InstanceLearnerTest.scene(40,false);
        InstanceLearner restored=InstanceLearner.forField(buf,a);
        check(Arrays.equals(buf,restored.pack()),"codec mismatch");
        restored.reviews.add(make(10,false),0,100);
        check(Arrays.equals(buf,restored.pack()),"duplicate save");
        restored.reviews.add(make(10,false),2,100);
        check(history(restored.reviews).rounds==10&&history(restored.reviews).mixed==9,"relabel is not a new group");
        Hint wrong=make(72,true);wrong.sample=VisitPreference.Input.from(wrong,VisitPreference.TISSUE,.57,.14);
        boolean blocked=false;try{restored.reviews.add(wrong,1,1);}catch(IllegalArgumentException ok){blocked=true;}
        check(blocked,"incompatible family");
        byte[] old=GroupReviewTest.bytes(good,true);
        ReviewProfile legacy=GroupReviewTest.read(old,true);
        check(!legacy.rich()&&history(legacy).legacy==20,"invented history");
        legacy.add(make(28,true),1,11);check(history(legacy).mixed==0,"borrowed history");
        for(int count:new int[]{0,1,3,4,11,31,buf.length-2,buf.length-1,buf.length+1})reject(()->InstanceLearner.forField(Arrays.copyOf(buf,count),a));
        byte[] damaged=buf.clone();Arrays.fill(damaged,buf.length-5,buf.length-1,(byte)255);
        reject(()->InstanceLearner.forField(damaged,a));
        for(int j=0;j<410;j++){
            Hint q=make(100+j,j%3==0);restored.reviews.add(q,j%3==0?1:0,100+j/2);
        }
        InstanceLearner max=InstanceLearner.forField(restored.pack(),a);
        check(history(max.reviews).examples()==384,"capacity");
        check(InstanceLearner.describe(max.pack()).length()<300,"too long");
        System.out.println("VisitPreferenceTest PASS "+tests);
    }
}
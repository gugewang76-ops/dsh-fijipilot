package lens;
import java.util.*;
import java.io.*;
import static lens.ExperimentTest.*;

public final class GroupReviewTest {
    static BoundaryAdvisor.Hint example(boolean split,int group,boolean type){
        BoundaryAdvisor.Hint h=new BoundaryAdvisor.Hint(new DenseMerge.Pair(1,2),split?new DenseSplit.Cut(1):null,12,12,.71,"test",false,new float[12]);
        h.visual=type?.47:.53;
        h.cue=new float[26];Arrays.fill(h.cue,(type?.29f:.71f)+.0005f*group);
        return h;
    }
    static byte[] bytes(ReviewProfile p,boolean rounds)throws Exception{
        ByteArrayOutputStream buf=new ByteArrayOutputStream();
        p.write(new DataOutputStream(buf),rounds);return buf.toByteArray();
    }
    static ReviewProfile read(byte[] b,boolean rounds)throws Exception{
        ReviewProfile p=new ReviewProfile();
        p.read(new DataInputStream(new ByteArrayInputStream(b)),rounds);return p;
    }
    static BoundaryAdvisor.Hint rank(ReviewProfile p,boolean split,int group,boolean type){
        BoundaryAdvisor.Hint h=example(split,group,type);
        p.assess(h,new double[]{.7,.7,.6},true);return h;
    }
    public static void main(String[] args)throws Exception{
        tests=0;
        for(boolean split:new boolean[]{true,false}){
            ReviewProfile good=new ReviewProfile(),one=new ReviewProfile(),flip=new ReviewProfile(),reject=new ReviewProfile();
            for(int j=1;j<=9;j++){
                BoundaryAdvisor.Hint a=example(split,j,true),b=example(split,j,false);
                int k=j%2+1;
                good.add(a,k,j);good.add(b,0,j);
                one.add(a,k,1);one.add(b,0,1);
                flip.add(a,j%2,j);flip.add(b,1-j%2,j);
                reject.add(a,0,j);reject.add(b,0,j);
                if(j<5)check(!good.canTransfer(split),"early learning");
            }
            check(good.canTransfer(split)&&!good.canTransfer(!split),"only one action enabled");
            for(ReviewProfile p:Arrays.asList(one,flip,reject)){
                check(!p.canTransfer(split),"unreliable transfer");
                BoundaryAdvisor.Hint test=rank(p,split,13,false);
                check(test.feedback==0&&!test.veto&&!test.repeat,"negative votes suppressed other fields");
            }
            check(rank(good,split,16,true).feedback>0&&rank(good,split,16,false).feedback<0,"signs");
            check(rank(one,split,1,true).repeat&&rank(one,split,1,true).prompt.contains("改画"),"positive and redraw");
            check(rank(one,split,1,false).veto,"same example negative");
            int prior=one.submission(Collections.emptyList(),Arrays.asList(example(split,3,false),example(split,30,true)));
            check(prior==1,"partially resubmitting");
            byte[] b=bytes(good,true);
            ReviewProfile saved=read(b,true);check(saved.canTransfer(split),"rounds not saved");
            saved.add(example(split,4,false),0,19);check(Arrays.equals(b,bytes(saved,true)),"same opinion doubled");
            saved.add(example(split,4,false),2,19);
            check(!rank(saved,split,4,false).veto&&rank(saved,split,4,false).prompt.contains("改画"),"updated example");
            ReviewProfile old=read(bytes(good,false),false);
            check(!old.canTransfer(split)&&rank(old,split,2,true).repeat,"loss of legacy");
            check(!read(bytes(old,true),true).canTransfer(split),"invented validation groups");
            for(int bad:new int[]{4,8}){
                byte[] corrupt=b.clone();Arrays.fill(corrupt,b.length-bad,b.length-bad+4,(byte)255);
                reject(()->read(corrupt,true));
            }
            for(int i=0;i<396;i++)saved.add(example(split,i,true),1,i+1);
            check(read(bytes(saved,true),true).summary().contains("384"),"capacity");
        }
        System.out.println("GroupReviewTest OK "+tests);
    }
}

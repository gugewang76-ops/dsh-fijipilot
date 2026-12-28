package lens;
import java.io.*;
import java.util.*;
import static lens.ExperimentTest.*;
/** The local gate sees only a set of votes per submission, no raw pixels. */
public final class FeedbackTransferTest {
    static CellCheck cell(int i,boolean counted,boolean type,double prior){
        double[] raw=new double[17];
        raw[0]=(type?.28:.72)+i*.001;
        raw[15]=type?.35:.6;
        return new CellCheck(i,1,raw,counted?1-prior:prior,counted?i+1:0,counted?null:new int[]{i},true,"test");
    }
    static List<CellCheck.Edit> edits(int k,boolean flip,boolean counted,boolean redraw){
        CellCheck a=cell(k,counted,!flip,.47),b=cell(k,counted,flip,.53);
        return Arrays.asList(new CellCheck.Edit(a,redraw?2:counted?0:1,null),new CellCheck.Edit(b,counted?1:0,null));
    }
    static byte[] write(ObjectVotes votes)throws Exception{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        votes.write(new DataOutputStream(bytes));return bytes.toByteArray();
    }
    static ObjectVotes read(byte[] data)throws Exception{
        ObjectVotes v=new ObjectVotes();
        v.read(new DataInputStream(new ByteArrayInputStream(data)));return v;
    }
    public static void main(String[] args)throws Exception{
        tests=0;
        for(boolean counted:new boolean[]{true,false}){
            ObjectVotes good=new ObjectVotes(),bad=new ObjectVotes(),same=new ObjectVotes(),one=new ObjectVotes();
            ArrayList<CellCheck.Edit> all=new ArrayList<>();
            for(int k=0;k<10;k++){
                List<CellCheck.Edit> u=edits(k,false,counted,k%2==0);
                good.record(u);all.addAll(u);same.add(u.get(0));
                bad.record(edits(k,k%2==0,counted,k%2==0));
                if(k<4)check(!good.canTransfer(counted),"too few rounds");
            }
            one.record(all);
            check(good.canTransfer(counted)&&!good.canTransfer(!counted),"positive held-out comparison");
            check(!same.canTransfer(counted)&&!bad.canTransfer(counted)&&!one.canTransfer(counted),"one-sided, alternating or one field");
            CellCheck target=cell(14,counted,true,.47),unchanged=cell(14,counted,false,.53);
            check(good.adjustment(target)>0&&good.adjustment(unchanged)<0,"direction");
            check(good.adjustment(target)-good.adjustment(unchanged)>.06,"insufficient to swap order");
            check(bad.adjustment(target)==0&&same.adjustment(target)==0&&one.adjustment(target)==0,"insufficient evidence");
            check(good.adjustment(cell(13,!counted,true,.47))==0,"cross-state");
            byte[] bytes=write(good);ObjectVotes saved=read(bytes);
            check(saved.canTransfer(counted)&&saved.adjustment(target)==good.adjustment(target),"serialization");
            saved.record(edits(4,false,counted,true));check(Arrays.equals(bytes,write(saved)),"artificial new round");
            for(int i=0;i<10;i++)saved.record(edits(i,i%2==0,counted,i%2==0));
            check(!saved.canTransfer(counted),"gate did not close");
            for(int i=10;i<190;i++)saved.record(edits(i,false,counted,false));
            check(saved.bank.size()==320&&read(write(saved)).bank.size()==320,"capacity");
        }
        System.out.println("FeedbackTransferTest PASS "+tests);
    }
}
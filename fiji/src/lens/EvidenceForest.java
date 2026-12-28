package lens;

import java.io.*;
import java.util.Arrays;

/** Bounded, acyclic numeric decision trees from project resources only. */
final class EvidenceForest {
    private static final class Tree {
        int[] left,right,feature;
        float[] split,value;
        Tree(DataInputStream in,int dim)throws IOException{
            int count=in.readInt();
            if(count<1||count>1023)throw new IOException();
            left=new int[count];right=new int[count];feature=new int[count];
            split=new float[count];value=new float[count];
            for(int i=0;i<count;i++){
                left[i]=in.readInt();right[i]=in.readInt();feature[i]=in.readInt();
                split[i]=in.readFloat();value[i]=in.readFloat();
                if(!Float.isFinite(split[i])||!(value[i]>=0&&value[i]<=1))throw new IOException();
                if(left[i]==-1&&right[i]==-1)continue;
                if(left[i]<=i||right[i]<=i||left[i]>=count||right[i]>=count||feature[i]<0||feature[i]>=dim)throw new IOException();
            }
        }
        float score(double[] x){
            int j=0;
            while(left[j]!=-1)j=(float)x[feature[j]]<=split[j]?left[j]:right[j];
            return value[j];
        }
    }
    private final Tree[] trees;
    private final int dim;
    EvidenceForest(String file,int dim){
        this.dim=dim;
        InputStream stream=getClass().getResourceAsStream("/lens/"+file);
        if(stream==null)throw new IllegalArgumentException("缺少复核模型，请检查安装");
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(stream))){
            byte[] header=new byte[8];in.readFully(header);
            if(!Arrays.equals(header,"FPOR001\n".getBytes("US-ASCII"))||in.readInt()!=dim)throw new IOException();
            int n=in.readInt();
            if(n<1||n>256)throw new IOException();
            trees=new Tree[n];
            for(int i=0;i<n;i++)trees[i]=new Tree(in,dim);
            if(in.read()!=-1)throw new IOException();
        }catch(IOException e){throw new IllegalArgumentException("复核模型损坏，请检查安装",e);}
    }
    double score(double[] x){
        if(x.length!=dim)throw new IllegalArgumentException("复核特征不完整");
        double sum=0;
        for(Tree t:trees)sum+=t.score(x);
        return sum/trees.length;
    }
}

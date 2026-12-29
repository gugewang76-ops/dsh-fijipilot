package lens;

import java.util.*;

/** Extra negative control for cross-round ranking. Does the direction of a
 * change in descriptors recur across submissions more consistently than
 * after shuffling explicit decisions within each submission? This check
 * cannot establish independence, clinical utility or accuracy. */
final class RoundSignal {
    private static final int SHUFFLES=511, LIMIT=3;
    private final int dim;
    private final SortedMap<Integer,Batch> data=new TreeMap<>();
    private final class Batch {
        final List<float[]> items=new ArrayList<>();
        final BitSet revised=new BitSet();
        int[] index;
        int n;
        boolean prepare(){
            n=revised.cardinality();
            if(n==0||n==items.size())return false;
            index=new int[items.size()];
            for(int i=0;i<index.length;i++)index[i]=i;
            return true;
        }
        void addDirection(double[] total,double[] v,Random rng){
            if(rng!=null)for(int i=index.length-1;i>0;i--){
                int j=rng.nextInt(i+1),k=index[j];index[j]=index[i];index[i]=k;
            }
            Arrays.fill(v,0.);
            for(int i=0;i<index.length;i++){
                float[] x=items.get(i);
                double sign=revised.get(index[i])?1./n:-1./(index.length-n);
                for(int j=0;j<dim;j++)v[j]+=sign*x[j];
            }
            // Directions are compared at the submission level. A large
            // field, or one with strong contrast, does not get extra votes.
            double len=0;
            for(double x:v)len+=x*x;
            len=Math.sqrt(Math.max(1e-6,len));
            for(int j=0;j<dim;j++)total[j]+=v[j]/len;
        }
    }
    RoundSignal(int width){dim=width;}
    void add(int round,boolean changed,float[] vector){
        if(round<1)return;
        if(vector==null||vector.length!=dim)throw new IllegalArgumentException("多轮复核特征不符");
        Batch b=data.computeIfAbsent(round,k->new Batch());
        if(changed)b.revised.set(b.items.size());
        b.items.add(vector);
    }
    private double agreement(List<Batch> mixed,Random rng){
        double[] total=new double[dim],v=new double[dim];
        for(Batch b:mixed)b.addDirection(total,v,rng);
        double d=0;for(double x:total)d+=x*x;
        return d;
    }
    boolean passes(){
        List<Batch> mixed=new ArrayList<>();
        for(Batch b:data.values())if(b.prepare())mixed.add(b);
        if(mixed.size()<4)return false;
        double observed=agreement(mixed,null);
        if(!(observed>mixed.size()))return false;
        Random rng=new Random(0x4650524cL);
        int hits=0;
        for(int i=0;i<SHUFFLES;i++){
            if(agreement(mixed,rng)>=observed-1.e-8&&++hits>LIMIT)return false;
        }
        return true;
    }
}

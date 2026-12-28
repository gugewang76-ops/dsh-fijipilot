package lens;
import ij.ImagePlus;
import ij.process.ByteProcessor;
import ij.process.ShortProcessor;
import java.util.*;

public final class SeedCellsTest {
    static void ok(boolean condition,String why){if(!condition)throw new AssertionError(why);}
    static void rejected(Runnable op){
        try{op.run();throw new AssertionError("expected invalid input");}catch(IllegalArgumentException expected){}
    }
    static int count(int[] ids,int k){int n=0;for(int v:ids)if(v==k)n++;return n;}
    public static void main(String[] args){
        int w=144,h=100,n=w*h;
        ByteProcessor nuclei=new ByteProcessor(w,h);
        ShortProcessor body=new ShortProcessor(w,h);
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            double d=Math.min(Math.hypot(x-48,y-48),Math.hypot(x-88,y-48));
            nuclei.set(x,y,d<=10?210:6);
            body.set(x,y,d<=24?9000:d<=30?2020:60);
        }
        byte[] srcN=((byte[])nuclei.getPixels()).clone();
        short[] srcC=((short[])body.getPixels()).clone();
        ImagePlus a=new ImagePlus("nu",nuclei),b=new ImagePlus("cyto",body);
        SeedCells.Output q=SeedCells.run(a,b,false,0),p=SeedCells.run(a,b,true,0);
        ok(Arrays.equals(p.labels,SeedCells.run(a,b,true,0).labels),"non-determinism");
        ok(Arrays.equals(srcN,(byte[])nuclei.getPixels())&&Arrays.equals(srcC,(short[])body.getPixels()),"original channels changed");
        ok(p.labels.length==n&&count(p.labels,0)>n*.4,"background");
        int i=p.labels[48*w+48],j=p.labels[48*w+88];
        ok(i>0&&j>0&&i!=j&&count(p.labels,i)>1100&&count(p.labels,j)>1100,"seeds not separated");
        ok(count(p.labels,0)+count(p.labels,i)+count(p.labels,j)==n,"additional cell");
        ok(count(p.labels,0)<count(q.labels,0),"weak ring not extended");
        ok(Arrays.stream(SeedCells.run(a,b,true,2000).labels).allMatch(x->x==0),"minimum nuclear area");
        ImagePlus empty=new ImagePlus("empty",new ByteProcessor(w,h));
        ok(count(SeedCells.run(empty,b,true,0).labels,0)==n,"ghost nucleus");
        ok(count(SeedCells.run(a,empty,true,0).labels,0)==n,"ghost cytoplasm");
        rejected(()->SeedCells.run(a,a,true,0));
        rejected(()->SeedCells.run(a,b,false,-1));
        rejected(()->SeedCells.run(new ImagePlus("wrong",new ByteProcessor(w+1,h)),b,true,0));
        System.out.println("SeedCellsTest OK, foreground "+(n-count(q.labels,0))+" -> "+(n-count(p.labels,0)));
    }
}

package lens;

import ij.ImagePlus;
import ij.ImageStack;
import ij.WindowManager;
import ij.process.ImageProcessor;
import ij.process.ShortProcessor;
import java.util.*;
import javax.swing.*;
import static lens.Segments.check;

/** Opt-in copy for 32-bit containers containing unsigned 16-bit integer samples.
 * Never rounds, maps display levels, overwrites a source or projects Z or time.
 */
final class ExactPlanes {
    private static final String KEY="FijiPilot.exact16.source";
    final int source,c,z,t,nc,nz,nt,w,h;
    private final String name;
    private int copy;
    ExactPlanes(ImagePlus im){
        check(im!=null&&im.getProcessor()!=null&&im.getBitDepth()==32,"请选择当前打开的 32 位灰度原图");
        source=im.getID();name=im.getTitle();c=im.getC();z=im.getZ();t=im.getT();
        nc=im.getNChannels();nz=im.getNSlices();nt=im.getNFrames();w=im.getWidth();h=im.getHeight();
        check(nc>=1&&nc<=1024&&(long)nc*nz*nt==im.getStackSize(),"请先确认 Fiji 的通道和 Z/T 维度");
    }
    String label(){
        return "32 位原图 #"+source+" · "+nc+" 通道 · Z "+z+"/"+nz+" · T "+t+"/"+nt;
    }
    void checkView(ImagePlus im){
        check(im.getProcessor()!=null&&im.getID()==source&&im.getWidth()==w&&im.getHeight()==h&&
            im.getBitDepth()==32&&im.getNChannels()==nc&&im.getNSlices()==nz&&im.getNFrames()==nt&&
            im.getZ()==z&&im.getT()==t&&Objects.equals(im.getTitle(),name),"原图或 Z/T 已变化，请重新选择");
    }
    private String message(int ch,int k,float x){
        return "C"+ch+" 在 ("+(k%w)+","+(k/w)+") 为 "+x+"，无法原值转为 16 位。未生成副本。请保留 32 位测量，勿为运行模型强制取整或归一化";
    }
    ImagePlus create(ImagePlus im){
        checkView(im);
        long pixels=(long)w*h;
        check(pixels<=Integer.MAX_VALUE&&pixels*nc<=Integer.MAX_VALUE&&
            Segments.room(pixels*(2L*nc+18)+32L*1024*1024+1),
            "创建全通道副本的可用内存不足，请裁小视野或调高 Fiji 内存");
        check(!im.isLocked()&&im.lockSilently(),"原图正在被使用，请稍后再试");
        try{
            checkView(im);
            ImageStack src=im.getStack(),out=new ImageStack(w,h);
            for(int ch=1;ch<=nc;ch++){
                int index=im.getStackIndex(ch,z,t);
                ImageProcessor p=src.getProcessor(index);
                check(p!=null&&p.getBitDepth()==32&&p.getWidth()==w&&p.getHeight()==h,"通道位深或尺寸不一致");
                short[] q=new short[(int)pixels];
                for(int i=0;i<q.length;i++){
                    if((i&65535)==0)Segments.interrupted();
                    float v=p.getf(i);
                    if(!Float.isFinite(v)||v<0||v>65535||v!=(int)v)throw new IllegalArgumentException(message(ch,i,v));
                    q[i]=(short)(int)v;
                }
                out.addSlice(src.getSliceLabel(index),new ShortProcessor(w,h,q,null));
            }
            // Re-read the raw stack before returning a new window. Protect even against
            // writers that changed a backing pixel array without taking the ImageJ lock.
            checkView(im);
            for(int ch=1;ch<=nc;ch++){
                ImageProcessor p=im.getStack().getProcessor(im.getStackIndex(ch,z,t));
                short[] q=(short[])out.getPixels(ch);
                for(int i=0;i<q.length;i++){
                    if((i&65535)==0)Segments.interrupted();
                    if(p.getf(i)!=(q[i]&65535))throw new IllegalArgumentException("读取时原图像素发生变化，未生成副本");
                }
            }
            checkView(im);
            ImagePlus made=new ImagePlus("原值16 · Z"+z+" T"+t+" · "+name,out);
            made.setDimensions(nc,1,1);made.setOpenAsHyperStack(nc>1);made.setPosition(c,1,1);
            Engine.copyScale(im,made);made.getProcessor().resetMinAndMax();
            copy=made.getID();made.setProperty(KEY,this);
            return made;
        }finally{im.unlock();}
    }
    static ExactPlanes of(ImagePlus im){
        Object p=im.getProperty(KEY);
        return p instanceof ExactPlanes&&((ExactPlanes)p).copy==im.getID()?(ExactPlanes)p:null;
    }
    static void mention(Analysis a){
        ExactPlanes m=of(a.src);
        if(m!=null)a.events.add("副本建立时逐像素核对原值 · "+m.label()+" · 仅当前平面的全通道副本");
    }
    static void write(Analysis a){
        ExactPlanes m=of(a.src);
        if(m==null)return;
        Map<String,String> f=a.result.summary;
        f.put("sourceCopy","uint16_exact_at_creation");f.put("originalBits","32");
        f.put("originalChannels",""+m.nc);f.put("originalZ",""+m.z);f.put("originalT",""+m.t);
        f.put("originalSlices",""+m.nz);f.put("originalFrames",""+m.nt);
        a.result.warnings.add("测量源为 16 位副本，建立时已逐值核对。"+m.label()+"。未做投影或时间合并");
    }
    static void start(ExperimentPanel lab){
        Desk d=lab.d;
        check(!d.batch.active&&!d.flow.recording&&!d.recording&&!lab.busy&&d.vision.draft==null&&!d.pairs.dirty,
            "请先完成录制、批次或待确认的修改");
        ImagePlus selected=WindowManager.getCurrentImage();
        if(selected==d.work&&d.a!=null)selected=d.a.src;
        final ImagePlus im=selected;
        check(im!=null&&im!=d.work&&im.getWindow()!=null,"请先在 Fiji 点选要复制的 32 位原图");
        ExactPlanes task=new ExactPlanes(im);
        final Analysis old=d.a;final int rev=d.revision;
        final String previous=old==null?"":"\n将切换分析图。请先导出本图已有的标记、计数和核定结果。";
        if(!d.yes("从「"+im.getTitle()+"」创建副本并切换到该副本？\n"+task.label()+
            "\n只复制当前 Z/T 的全部通道，不复制选区或显示设置。\n只有每个原值都是 0–65535 内的整数才会继续，原图保持打开。"+previous))return;
        check(!lab.busy&&old==d.a&&rev==d.revision,"已有其他操作，请重新选择");
        lab.busy=true;lab.note("正在逐通道检查 32 位原始读数…");
        new SwingWorker<ImagePlus,Void>(){
            protected ImagePlus doInBackground(){return task.create(im);}
            protected void done(){
                lab.busy=false;
                try{
                    ImagePlus made=get();
                    if(!d.isDisplayable())return;
                    task.checkView(im);
                    check(im.getWindow()!=null&&rev==d.revision&&d.a==old,"当前任务或原图已改变，请重新开始");
                    made.show();Params p=d.fresh(false);p.channel=task.c;
                    d.bind(made,p);lab.measure.setText(""+task.c);
                    if(task.nc==1)lab.nuc.setText("1");
                    d.tabs.setSelectedComponent(lab.page);
                    lab.note("已绑定原值副本 · "+task.label()+"。请重新核对核通道和测量通道");
                }catch(Exception e){d.fail(e.getCause()==null?e:e.getCause());}
            }
        }.execute();
    }
}

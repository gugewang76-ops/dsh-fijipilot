package lens;

/** Experiment rules. Per-image results, edited geometry and file paths never enter the template. */
public class Params {
    public String mode="IF",threshold="otsu",region="full",review="errors",channelLabel="",pair="";
    public int channel=1,structureChannel=0,lanes=6,rows=2,boxW=48,boxH=20,gap=3;
    public double low=0,high=65535,minArea=3;
    public boolean autoBands=false,dark=true,physical=false,excludeEdge=false,watershed=false,splitTouching=false,dense=false,background=false;
    public int expectedBits=0;
    public void validate() {
        if(pair==null||!pair.isEmpty()&&!"IF".equals(mode))throw new IllegalArgumentException("双通道仅用于 IF");
        if(!pair.isEmpty())new PairPlan(pair).validate(channel,expectedBits);
        if (!("IF".equals(mode)||"WB".equals(mode))||!("triangle".equals(threshold)||"li".equals(threshold)||"otsu".equals(threshold)||"fixed".equals(threshold)||"review".equals(threshold))||
            !("full".equals(region)||"manual".equals(region)||"fixed".equals(region)||"auto".equals(region))||
            !("all".equals(review)||"errors".equals(review))||channelLabel==null||channelLabel.length()>160||
            (dense&&!splitTouching)||(splitTouching&&!watershed)||channel<1||channel>1024||structureChannel<0||structureChannel>1024||lanes<1||lanes>128||rows<1||rows>2||boxW<2||boxH<2||boxW>50000||boxH>50000||
            gap<0||gap>10000||!Double.isFinite(low)||!Double.isFinite(high)||low>high||!Double.isFinite(minArea)||minArea<0||
            !(expectedBits==0||expectedBits==8||expectedBits==16||expectedBits==32))
            throw new IllegalArgumentException("参数无效，请检查通道、尺寸、阈值及复用规则");
    }
    public boolean automatic(){return threshold.equals("otsu")||threshold.equals("li")||threshold.equals("triangle");}
    public Params copy(){
        Params p=new Params();
        try{for(java.lang.reflect.Field f:Params.class.getFields())f.set(p,f.get(this));}
        catch(ReflectiveOperationException e){throw new IllegalStateException(e);}
        return p;
    }
}

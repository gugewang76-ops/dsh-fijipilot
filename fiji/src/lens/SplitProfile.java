package lens;
import ij.plugin.filter.EDM;
import ij.process.ByteProcessor;
import ij.process.ImageProcessor;
import java.util.Arrays;

/** Marker watershed for bright, compact objects. Never removes boundary pixels. */
final class SplitProfile {
    private SplitProfile(){}
    private static final double GAIN=1.3, PROMINENCE=0.28, SEPARATION=1.3;

    private static void interrupt(){
        if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
    }

    // Two separable box filters smooth isolated bright texture peaks.
    private static void smooth(float[] values,float[] tmp,int w,int h,int r){
        for(int pass=0;pass<2;pass++){
            for(int y=0;y<h;y++){
                int start=y*w;double sum=0;
                for(int x=-r;x<w;x++){
                    if(x+r<w)sum+=values[start+x+r];
                    if(x>r)sum-=values[start+x-r-1];
                    if(x>=0)tmp[start+x]=(float)(sum/(Math.min(w-1,x+r)-Math.max(0,x-r)+1));
                }
            }
            for(int x=0;x<w;x++){
                double sum=0;
                for(int y=-r;y<h;y++){
                    if(y+r<h)sum+=tmp[(y+r)*w+x];
                    if(y>r)sum-=tmp[(y-r-1)*w+x];
                    if(y>=0)values[y*w+x]=(float)(sum/(Math.min(h-1,y+r)-Math.max(0,y-r)+1));
                }
            }
            interrupt();
        }
    }

    // Weights below use [bias, 32 inputs, output weight] per hidden unit
    // followed by one output bias. Trained on BBBC039 training fields only.
    private static final float[] NET={
            -0.659642696f,-0.21285677f,0.212565765f,0.916897893f,-1.4993602f,-0.335176587f,-0.600326061f,1.28903854f,
            -0.240234643f,0.0292389076f,0.146653786f,-0.0414853767f,0.149837643f,0.848724246f,-0.827736616f,0.76355207f,
            1.06875253f,1.3697964f,0.33990255f,0.179139853f,-0.270105839f,-0.242473319f,0.650541246f,0.264619768f,
            0.579696059f,1.26442468f,0.677551091f,1.94028831f,-2.08042336f,-0.119323432f,-0.308289111f,0.401207387f,
            -0.336891323f,0.10419064f,1.03170037f,-2.62157845f,-0.29081279f,2.38854003f,-0.30990544f,-1.09584451f,
            -0.556362987f,-0.624345243f,0.280250192f,0.124084882f,-0.211589411f,-0.000851035526f,0.368370265f,1.37407649f,
            -0.0375291705f,-0.564571559f,0.0666530356f,0.742938399f,0.0721580982f,-0.145915523f,0.0513770655f,0.0454289019f,
            -0.00664858706f,-2.01868176f,-0.0413601175f,-0.0422423966f,-0.359690875f,-0.0876290053f,-0.552006364f,0.0175113361f,
            -0.00301349349f,0.101837493f,-0.275408894f,0.30563572f,-1.45897758f,1.54870629f,-0.287632793f,-1.47170055f,
            1.04862714f,0.419551373f,0.766346335f,1.0768981f,0.571527839f,-0.00149825367f,0.217514291f,0.489936411f,
            -0.268779695f,-0.16109854f,1.64053297f,-0.124627635f,0.272385806f,-3.19131112f,-0.132789269f,-0.0997376442f,
            0.131274685f,0.115005277f,-0.886859238f,4.0661273f,-0.125236005f,0.480900288f,-0.91303885f,-4.63871527f,
            -0.802851915f,-0.0188399665f,0.0457948074f,0.112551138f,-0.221910998f,-0.32181865f,2.135216f,0.870222688f,
            -0.399421245f,0.653003275f,-0.225100651f,0.37804991f,-0.060221564f,0.21631445f,-0.453918606f,-0.256421238f,
            0.20346576f,-0.12603274f,0.157566801f,0.904734612f,0.169839904f,-0.223638505f,0.272004813f,-0.297824055f,
            -0.634027779f,-0.819713533f,-0.0956575498f,-0.168625847f,0.515483677f,3.8765955f,-0.068667151f,0.0270907264f,
            0.210151434f,-1.58741546f,-1.41000915f,-0.0178264137f,0.163356394f,0.283151031f,0.330192655f,0.0895076618f,
            -0.108176678f,-1.55468237f,0.890253484f,0.117451109f,-1.00051606f,2.63727832f,-0.0193705149f,1.26412249f,
            -0.311778694f,0.0498448052f,-0.291650653f,-0.0733412728f,-0.0168580171f,-1.42078495f,-0.461607277f,-0.881305635f,
            -0.0866176561f,1.3135246f,-0.275940388f,-0.393765509f,-0.442044318f,-0.0784210935f,0.155126452f,3.07315326f,
            -0.0133566968f,-0.168647587f,-0.222694963f,1.1245631f,-3.20888114f,0.283693939f,0.315051645f,0.217715934f,
            -0.637429833f,0.229157627f,1.24185443f,-2.68799996f,-0.0776963979f,0.652523339f,-1.52076936f,-0.226537183f,
            -0.0377324633f,0.315066248f,-0.0023689263f,0.292447865f,-0.235562056f,-0.261568785f,-0.555260122f,1.75501847f,
            -0.457005262f,0.0766811967f,-0.165542081f,2.81667185f,0.354748011f,-0.105177246f,0.201543421f,-0.27512297f,
            1.29724085f,-0.934787273f,-0.0154069578f,-0.034410242f,-0.330528587f,-0.00813298114f,-0.725892544f,0.0565553531f,
            -0.0776736587f,-0.000217127381f,0.151269272f,-0.314529866f,-1.15957904f,1.00655341f,-0.452147156f,0.24475497f,
            -1.07956779f,1.45827711f,0.617604434f,1.18609059f,-0.094872877f,0.175504431f,0.0198315866f,0.0467867777f,
            -0.211556822f,-0.249695465f,-0.36397019f,1.3218112f,-0.120590359f,-3.51450658f,0.309586525f,0.152133614f,
            0.417911947f,-0.436875522f,-0.027312234f,-4.21063709f,0.342258364f,-0.0874214098f,-0.308605045f,0.192868233f,
            0.594846785f,0.0392174758f,0.00981956907f,0.096684441f,0.610974848f,-0.250748217f,-2.54500031f,0.0921367705f,
            -0.0141790966f,1.4743011f,0.198229805f,0.16100806f,0.289139092f,0.761768103f,0.288006961f,0.16920279f,
            0.0134555073f,-0.277688295f,-0.317276329f,-1.62316513f,0.403008968f,0.684062004f,1.25676954f,-0.278467953f,
            0.150582045f,0.155036196f,0.299857914f,0.477165431f,-0.539380431f,0.758518934f,0.622832298f,0.349869758f,
            -0.153018668f,-2.64263153f,-0.416337848f,-0.0909330621f,0.0119111957f,0.0605532303f,-0.61548537f,-0.347937793f,
            3.19473267f,2.24919033f,0.0907855332f,0.170851246f,-1.47598565f,1.1898936f,0.315180689f,-1.6414777f,
            0.291591972f,-0.53600955f,0.000468365382f,0.224503934f,-0.0686359629f,-0.626637936f,-0.99006027f,0.331813931f,
            -0.0496185347f,-3.42977667f,-0.915383339f,-0.301691115f,0.00441315165f,0.162772506f,-0.258393884f,-11.3664904f,
            -0.203298599f,-0.448757589f,-0.235381678f,1.14527702f,-0.00770952553f,-0.0462766737f,-0.271158516f,0.0348741449f,
            -0.206584483f,-0.0914154127f,0.43493095f,0.310223579f,-0.858234465f,-0.0139199505f,-1.39921975f,0.0425119773f,
            -0.414531618f,0.533858776f,-0.292288601f,-0.479330182f,-0.0397317335f,-0.249392614f,0.547656298f,-0.0326610766f,
            -0.58380717f,-0.279628277f,0.293807417f,1.95837402f,-0.538406372f,0.264865339f,1.00429213f,-0.396737963f,
            0.38856563f,-2.86699009f,0.106216401f,-0.260531962f,0.316371232f,-0.08090204f,1.38256502f,0.280410022f,
            -0.170122325f,-0.261416465f,1.05780792f,0.142497182f,-1.17028403f,1.10562623f,-0.139033511f,-0.325649828f,
            2.4586668f,-0.329739332f,0.210932359f,-0.331498981f,-0.225602165f,-0.712891519f,0.732042909f,0.768710971f,
            0.211285621f,-0.417112529f,1.02668822f,-0.993453681f,0.607758522f,-4.62449551f,-0.531522334f,-0.124675378f,
            0.0959845781f,0.130180925f,-0.238467768f,2.76945162f,-0.221912086f,0.57053709f,0.485857725f,-2.66779995f,
            1.34290159f,-0.0607388653f,-0.0902187601f,-0.268873483f,-0.160759166f,0.221245915f,0.085875839f,-0.20067367f,
            -1.09682715f,0.785186529f,-1.06172621f,0.828525305f,0.212988913f,1.04577613f,0.422745973f,0.133024439f,
            0.492857933f,-0.378583103f,0.608331621f,-1.94260895f,0.448074907f,-0.137313277f,-0.548875034f,0.779991269f,
            0.477162987f,0.294933558f,-0.305184573f,0.153074756f,0.109824479f,-2.95350766f,-0.108547769f,0.0230034124f,
            -0.704957545f,-1.62834251f,1.34262216f,0.0611876585f,0.14097853f,0.381174147f,-0.63536793f,0.092251204f,
            0.848322332f,0.221127644f,-0.73645103f,0.517467916f,-1.64210498f,-0.460643321f,-0.398361057f,-0.118799157f,
            -0.845639825f,0.770477653f,-0.138028428f,-0.256521732f,0.593870103f,-1.53381252f,-1.14628768f,0.751045763f,
            -0.345165402f,3.06517959f,0.183802903f,-0.0653067157f,-0.0772961304f,-0.318479091f,0.59534651f,-0.494334579f,
            -0.0592301972f,-0.318790883f,0.518481433f,1.73377609f,-0.256063461f,-0.0874881819f,0.0513172485f,-0.152949572f,
            1.13613594f,0.179516122f,0.0959340632f,0.888039708f,0.0922049955f,-1.26331699f,-2.36203074f,1.02100241f,
            0.933145404f,0.767136276f,0.425064445f,0.859083235f,-0.295442581f,-0.650145888f,0.148403257f,-1.73008311f,
            0.859044552f,0.845941663f,-0.257890671f,1.40740526f,-0.369883746f,-0.222659841f,0.587497413f,-0.331417114f,
            -0.159338742f,-2.16939425f,-0.201141775f,0.21961464f,-1.30556285f,-1.69564307f,0.620161772f,-0.185565978f,
            0.102048442f,0.535558105f,-0.782684863f,0.123201385f,0.269567996f,-1.72055483f,0.243832618f,0.85451448f,
            1.37913311f,-1.02271163f,-0.031113591f,-0.593414605f,-0.38690573f,0.13890627f,0.369572431f,-0.136232913f,
            -0.672246277f,3.990376f,0.454969317f,-0.808447957f,-0.666551828f,3.46040249f,-1.35617471f,-0.152235597f,
            0.381817728f,-0.008530166f,-0.236093298f,-0.841570079f,-0.345761329f,-0.365740061f,0.739305317f,-0.0783777311f,
            -1.27406991f,-0.0200838558f,0.298932344f,-0.368154258f,-1.37889981f,-0.111642838f,-0.150552869f,1.15482342f,
            0.0636328161f,-1.44613719f,0.638201237f,-0.499515921f,-0.468307734f,-0.277809352f,-0.212913185f,0.174409941f,
            0.33657974f,-0.108237118f,-0.412941366f,-6.47994041f,-1.231727f,0.738052785f,1.09943819f,-0.336612254f,
            -1.23672283f,0.138671011f,0.118529633f,-0.316073239f,-0.23665303f,-0.87379241f,-0.0643371195f,0.470666647f,
            1.4816339f,2.80981755f,1.44930279f,0.00976854749f,0.0705459416f,0.3794882f,0.943359256f,-0.119969621f,
            0.0774312317f,
    };

    private static void describe(float[] z,int off,float[] signal,int i,int w,int h,int radius,float scale){
        int x=i%w,y=i/w,k=(int)Math.round(radius*.707);
        int left=Math.max(x-radius,0),right=Math.min(x+radius,w-1);
        int up=Math.max(y-radius,0),down=Math.min(y+radius,h-1);
        int x0=Math.max(x-k,0),x1=Math.min(x+k,w-1);
        int y0=Math.max(y-k,0),y1=Math.min(y+k,h-1);
        float a=signal[y*w+left],b=signal[y*w+right],c=signal[up*w+x],d=signal[down*w+x];
        float e=signal[y0*w+x0],f=signal[y1*w+x1],g=signal[y1*w+x0],j=signal[y0*w+x1];
        float p=Math.min(a,b),q=Math.min(c,d),s=Math.min(e,f),t=Math.min(g,j);
        float P=Math.max(a,b),Q=Math.max(c,d),S=Math.max(e,f),T=Math.max(g,j);
        z[off]=scale*Math.min(Math.min(p,q),Math.min(s,t));
        z[off+1]=scale*Math.max(Math.max(P,Q),Math.max(S,T));
        z[off+2]=scale*Math.max(Math.max(p,q),Math.max(s,t));
        z[off+3]=scale*Math.min(Math.min(P,Q),Math.min(S,T));
        z[off+4]=scale*(a+b+c+d+e+f+g+j)*.125f;
    }

    private static float depression(float[] distance,float[] light,float[] z,int i,int w,int h){
        z[0]=distance[i]/12;z[1]=light[i];
        for(int step=0;step<3;step++){
            describe(z,2+10*step,distance,i,w,h,5+5*step,1f/12);
            describe(z,7+10*step,light,i,w,h,5+5*step,1);
        }
        float score=NET[544];
        for(int k=0;k<544;k+=34){
            float u=NET[k];
            for(int j=0;j<32;j++)u+=NET[k+1+j]*z[j];
            score+=Math.max(0,u)*NET[k+33];
        }
        return Math.max(0,Math.min(.90f,score));
    }

    // Predict distance depressions where a threshold mask hides touching edges.
    // Flat foreground has no intensity cues and uses only the smoothed EDM.
    private static long[] relief(ImageProcessor ip,ByteProcessor mask,int n,double low,Result result){
        int w=ip.getWidth(),h=ip.getHeight();
        byte[] fg=(byte[])mask.getPixels();
        ij.process.FloatProcessor map=new EDM().makeFloatEDM(mask,0,true);
        interrupt();
        if(map==null)throw new java.util.concurrent.CancellationException();
        float[] distance=(float[])map.getPixels(),light=new float[fg.length],scratch=new float[fg.length];
        double excess=0,min=Double.POSITIVE_INFINITY,max=Double.NEGATIVE_INFINITY;
        int thick=0;
        for(int i=0;i<fg.length;i++)if(fg[i]!=0){
            if(distance[i]>=4)thick++;
            double v=ip.getf(i);
            min=Math.min(min,v);max=Math.max(max,v);excess+=v-low;
        }
        // A random threshold on an almost empty field can create many thousands
        // of spurious peaks. Fall back to uncut components and request review.
        if(n>4096 && n>fg.length*.25 && thick<n*.05){
            result.warnings.add("前景密集且缺少厚实核心，已保留连通域。请核对空白、噪声和阈值");
            return null;
        }
        boolean texture=max>min && excess>0 && Double.isFinite(excess) && Double.isFinite(n/excess);
        if(texture){
            double scale=n/excess;
            for(int i=0;i<fg.length;i++)if(fg[i]!=0)light[i]=(float)Math.min(3,(ip.getf(i)-low)*scale);
            smooth(light,scratch,w,h,2);
        }
        smooth(distance,scratch,w,h,1);
        float[] features=new float[32];
        for(int i=0;i<fg.length;i++){
            if((i&32767)==0)interrupt();
            float adjustment=fg[i]==0 || !texture?0:depression(distance,light,features,i,w,h);
            scratch[i]=(float)(distance[i]*Math.max(.1,1-GAIN*adjustment));
        }
        smooth(scratch,light,w,h,1);
        long[] order=new long[n];int cursor=0;
        for(int i=0;i<fg.length;i++)if(fg[i]!=0){
            float z=Math.max(0,scratch[i]);
            order[cursor++]=((long)Float.floatToIntBits(z)<<32)|(i&0xffffffffL);
        }
        Arrays.sort(order);
        return order;
    }

    /** Paths point uphill. A peak points to itself until absorbed at a saddle. */
    private static int root(int[] parent,int at){
        int id=at;
        while(parent[id]!=id+1)id=parent[id]-1;
        while(at!=id){
            int next=parent[at]-1;parent[at]=id+1;at=next;
        }
        return id;
    }

    static int[] partition(ImageProcessor ip,ByteProcessor mask,int n,double low,Result result){
        int w=ip.getWidth(),h=ip.getHeight(),count=ip.getPixelCount();
        interrupt();
        Runtime runtime=Runtime.getRuntime();
        if(20L*count+8L*n>runtime.maxMemory()-runtime.totalMemory()+runtime.freeMemory())
            throw new IllegalArgumentException("粘连分割可用内存不足，请先裁剪图像或提高 Fiji 内存");
        long[] order=relief(ip,mask,n,low,result);
        if(order==null)return new int[count];
        int[] parent=new int[count],near=new int[8];
        float[] level=new float[count];
        for(int k=n-1;k>=0;k--){
            if((k&32767)==0)interrupt();
            int i=(int)order[k],x=i%w,y=i/w;
            level[i]=Float.intBitsToFloat((int)(order[k]>>>32));
            int num=0,best=-1,top=-1;
            for(int row=Math.max(0,y-1);row<=Math.min(h-1,y+1);row++)
                for(int col=Math.max(0,x-1);col<=Math.min(w-1,x+1);col++){
                    int j=row*w+col;
                    if(parent[j]==0)continue;
                    int peak=root(parent,j);
                    if(best<0 || level[j]>level[best])best=j;
                    if(top<0 || level[peak]>level[top])top=peak;
                    near[num++]=peak;
                }
            parent[i]=(best<0?i:best)+1;
            for(int j=0;j<num;j++){
                int p=near[j];
                if(p==top || parent[p]!=p+1)continue;
                double dx=p%w-top%w,dy=p/w-top/w;
                double height=level[p],radius=height*SEPARATION;
                if(height<2.25 || height-level[i]<Math.max(.35,PROMINENCE*height) || dx*dx+dy*dy<radius*radius)
                    parent[p]=top+1;
            }
        }
        for(int i=0;i<count;i++)if(parent[i]!=0)parent[i]=root(parent,i)+1;
        return parent;
    }
}

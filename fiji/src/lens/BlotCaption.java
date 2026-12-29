package lens;

import java.awt.Rectangle;

/** Detect an isolated rectangular, continuous-tone panel surrounded by white
 * page and separate dark printing. Used for localisation only. */
final class BlotCaption {
    static final String WARNING="疑似带文字的拼版图。蓝框内找带，正式定量请改用无标记原图";
    private BlotCaption(){}
    static Rectangle detect(float[] z,int w,int h,int step,int bits){
        if(bits!=8||w<180||h<110)return null;
        int top=h,bottom=-1,left=w,right=-1;
        // A long title underline can qualify on one row. Require a solid
        // vertical run, and abstain on two comparably wide separate panels.
        int start=0,second=0;
        for(int y=0;y<=h;y++){
            int n=0;
            if(y<h)for(int x=0;x<w;x++)if(z[y*w+x]<248)n++;
            if(n>.43*w)continue;
            if(y-start>bottom-top+1){
                second=Math.max(second,bottom-top+1);
                top=start;bottom=y-1;
            }else second=Math.max(second,y-start);
            start=y+1;
        }
        if(second>h*.12)return null;
        int height=bottom-top+1;
        if(height<h*.23||top<h*.035||bottom>h*.985)return null;
        for(int x=0;x<w;x++){
            int n=0;
            for(int y=top;y<=bottom;y++)if(z[y*w+x]<248)n++;
            if(n>.8*height){left=Math.min(left,x);right=x;}
        }
        int width=right-left+1;
        if(width<w*.43||width>.95*w||left<w*.03||width*height<.17*w*h)return null;
        int ink=0,white=0,outside=0,inside=0,inkRows=0;
        int margin=Math.max(3,w/90);
        for(int y=0;y<h;y++){
            int n=0;
            for(int x=0;x<w;x++){
                float v=z[y*w+x];
                if(x>=left&&x<=right&&y>=top&&y<=bottom){
                    if(v<249)inside++;
                }else if(x<left-margin||x>right+margin||y<top-margin||y>bottom+margin){
                    outside++;
                    if(v>252)white++;
                    if(v<110){ink++;n++;}
                }
            }
            if(n>=4&&n<.36*w)inkRows++;
        }
        if(inside<.967*width*height||outside<1||white<.82*outside||ink<.0012*outside||inkRows<.045*h)return null;
        return new Rectangle((left+1)*step,(top+1)*step,(width-2)*step,(height-2)*step);
    }
}

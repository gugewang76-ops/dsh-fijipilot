package lens;

/** Quantized, transient segmentation evidence kept for the current view only.
 * Six bytes per 2x2 block. No serialization, original pixels, or patient identifiers. */
final class ContactMap {
    private final int stride;
    private final byte[][] block;
    ContactMap(int w,float[][] maps){
        stride=(w+1)/2;
        block=new byte[6][maps[0].length];
        for(int j=0;j<6;j++){
            float scale=j==0||j==5?8:j==3||j==4?60:100;
            for(int k=0;k<maps[j].length;k++){
                block[j][k]=(byte)Math.max(-127,Math.min(127,Math.round(maps[j][k]*scale)));
            }
        }
    }
    int index(int x,int y){return (y>>1)*stride+(x>>1);}
    double fg(int i){return block[0][i]/8.;}
    double depth(int i){return block[1][i]/100.;}
    double center(int i){return block[2][i]/100.;}
    double dx(int i){return block[3][i]*.40;}
    double dy(int i){return block[4][i]*.40;}
    double edge(int i){return block[5][i]/8.;}
}
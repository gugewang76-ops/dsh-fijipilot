package lens;

import java.util.BitSet;
import java.util.Locale;
import java.util.Map;

/** Conservative image-only routing. No filenames, labels or experiment IDs. */
final class CellDomain {
    final double coreOverlap,bright,signal,cores;
    final boolean tissue,culture,broad;
    CellDomain(BitSet nuclear,int typical,int nuclei,float[] values,float high,float low){
        int lit=0,all=0,both=0;
        for(int i=0;i<values.length;i++){
            if(values[i]>=high)lit++;
            if(values[i]>=low){
                all++;
                if(nuclear.get(i))both++;
            }
        }
        int core=nuclear.cardinality();
        coreOverlap=both/(double)Math.max(1,core);
        bright=lit/(double)values.length;signal=all/(double)values.length;cores=core/(double)values.length;
        // A small positive fraction alone is not evidence of a tissue section.
        // Cell cultures can also be very sparse. Require agreement at nuclear pixels.
        tissue=nuclei>=6 && typical>=220 && typical<=2000 && coreOverlap<.45 && bright<.135
            && signal<.21 && cores>=.003 && cores<.245;
        culture=nuclei>=3 && typical>=60 && typical<=660 && coreOverlap>=.62
            && signal>=.003 && (bright<.61 && cores<.18||nuclei>=115&&typical<360&&bright<.90&&cores<.31);
        broad=nuclei>=3 && (typical>=420||cores>.15) && signal>=.15 && cores>=.045 && cores<.52;
    }
    String name(){return tissue?"sparse":culture?"culture":broad?"broad":"uncertain";}
    void record(Map<String,String> result){
        result.put("seedDomain",name());
        result.put("seedCoreOverlap",String.format(Locale.ROOT,"%.4f",coreOverlap));
        result.put("seedBrightFraction",String.format(Locale.ROOT,"%.4f",bright));
        result.put("seedDimFraction",String.format(Locale.ROOT,"%.4f",signal));
    }
}

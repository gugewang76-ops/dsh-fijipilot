package lens;
import ij.ImagePlus;
import ij.gui.Roi;
import java.util.*;

public class Result {
    public Map<String,String> summary=new LinkedHashMap<>();
    public List<Map<String,String>> rows=new ArrayList<>();
    public List<String> warnings=new ArrayList<>();
    public List<Roi> outlines=new ArrayList<>();
    public List<Roi> suspects=new ArrayList<>();
    final BitSet checked=new BitSet();
    final List<String> survey=new ArrayList<>();
    final List<String> boundaryReview=new ArrayList<>();
    List<Map<String,String>> stages=new ArrayList<>();
    public List<Roi> visionChecks=new ArrayList<>();
    int[] pairIds;
    ImagePlus pairMask;
    String pairRule="";
    public ImagePlus mask;
    public ImagePlus instances;
}

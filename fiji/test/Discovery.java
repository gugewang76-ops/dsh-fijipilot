import ij.*;
import javax.swing.SwingUtilities;
import java.awt.Window;
import java.awt.Frame;
public class Discovery {
    public static void main(String[] args){
        try{
            System.setProperty("plugins.dir",args[0]);
            new ImageJ(ImageJ.STANDALONE);
            Object entry=Menus.getCommands().get("FijiPilot Assistant");
            if(entry==null)throw new AssertionError("FijiPilot not registered in "+Menus.getPlugInsPath());
            System.out.println("ImageJ menu registration: "+entry);
            IJ.run("FijiPilot Assistant");
            SwingUtilities.invokeAndWait(()->{});
            boolean found=false;
            for(Window w:Window.getWindows()){
                if(w instanceof Frame&&w.isShowing()&&((Frame)w).getTitle().contains("FijiPilot"))found=true;
            }
            if(!found)throw new AssertionError("No FijiPilot window");
            System.out.println("Menu command opened FijiPilot from installed jar");
            System.exit(0);
        }catch(Throwable t){ t.printStackTrace();System.exit(1); }
    }
}

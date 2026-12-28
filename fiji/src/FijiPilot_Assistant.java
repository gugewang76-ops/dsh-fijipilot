import ij.plugin.PlugIn;
import javax.swing.SwingUtilities;
public class FijiPilot_Assistant implements PlugIn {
    public void run(String args){SwingUtilities.invokeLater(lens.Desk::open);}
}

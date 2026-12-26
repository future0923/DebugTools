import java.lang.management.ManagementFactory;
import com.sun.management.HotSpotDiagnosticMXBean;

public class HotSwapStartupProbe {
    public static void main(String[] args) throws Exception {
        // Spring's class loader hook initializes this helper before the application context is ready.
        Class.forName("io.github.future0923.debug.tools.hotswap.core.util.classloader.URLClassLoaderPathHelper");
        var bean = ManagementFactory.getPlatformMXBean(HotSpotDiagnosticMXBean.class);
        if (!Boolean.parseBoolean(bean.getVMOption("AllowEnhancedClassRedefinition").getValue())) {
            throw new AssertionError("Enhanced class redefinition is disabled");
        }
        System.out.println("Javassist URLClassPath proxy initialized, enhanced class redefinition enabled");
        System.exit(0);
    }
}

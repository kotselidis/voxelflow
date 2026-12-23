package io.github.kotselidis.voxelflow;

import uk.ac.manchester.tornado.api.TornadoExecutionPlan;

/** Access to TornadoVM, which may not be there. */
public final class GpuRuntime {
    private GpuRuntime() {
    }

    /** True when the JVM was started with TornadoVM on its module path. */
    public static boolean isAvailable() {
        return ModuleLayer.boot().findModule("tornado.runtime").isPresent();
    }

    /**
     * Initialises TornadoVM and returns its default backend in lower case, such as "metal".
     * Drivers are found through the thread's context class loader, which inside a game may be one
     * that cannot see them, so this must run before anything else touches TornadoVM.
     */
    public static String start() {
        Thread thread = Thread.currentThread();
        ClassLoader previous = thread.getContextClassLoader();
        thread.setContextClassLoader(TornadoExecutionPlan.class.getClassLoader());
        try {
            return TornadoExecutionPlan.getDefaultDevice().getTornadoVMBackend().name().toLowerCase();
        } finally {
            thread.setContextClassLoader(previous);
        }
    }
}

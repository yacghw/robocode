package net.sf.robocode.ui.battleview;

import net.sf.robocode.ui.renderframe.proto.BulletSnapshot;
import net.sf.robocode.ui.renderframe.proto.RenderFrame;
import net.sf.robocode.ui.renderframe.proto.RobotSnapshot;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.lang.invoke.MethodHandle;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Runtime bridge for Project Panama -> rcvulkand.
 *
 * Robocode is compiled with a Java 8 release target, so all Foreign Function
 * and Memory API access is done reflectively at runtime.
 */
final class PanamaVulkanBridge {

    private static final int ABI_VERSION = 4;

    private static final int CMD_BEGIN_FRAME = 1;
    private static final int CMD_ADD_ROBOT = 2;
    private static final int CMD_ADD_BULLET = 3;
    private static final int CMD_CLEAR = 6;

    private static final int FRAME_FORMAT_BGRA8 = 1;
    private static final int ROBOT_STATE_DEAD = 3;
    private static final int BULLET_STATE_FIRED = 0;
    private static final int BULLET_STATE_MOVING = 1;

    private static final long ADDRESS_SIZE = 8;

    private static final long COMMAND_STRUCT_SIZE = 144;
    private static final long COMMAND_OP_OFFSET = 0;
    private static final long COMMAND_TARGET_OFFSET = 4;
    private static final long COMMAND_ID_OFFSET = 8;
    private static final long COMMAND_FLAGS_OFFSET = 12;
    private static final long COMMAND_I_OFFSET = 16;
    private static final long COMMAND_F_OFFSET = 48;
    private static final long COMMAND_D_OFFSET = 80;

    private static final long FRAME_STRUCT_SIZE = 32;
    private static final long FRAME_WIDTH_OFFSET = 0;
    private static final long FRAME_HEIGHT_OFFSET = 4;
    private static final long FRAME_STRIDE_OFFSET = 8;
    private static final long FRAME_FORMAT_OFFSET = 12;
    private static final long FRAME_PIXELS_OFFSET = 16;

    private Object arena;
    private Object rendererSegment;
    private Object sceneSegment;
    private Object sceneHandleSlot;
    private Object commandSegment;
    private BufferedImage frameImage;
    private int[] framePixels;
    private Panama panama;
    private String lastError = "";
    private boolean opened;

    boolean open() {
        if (opened) {
            return true;
        }
        if (!hasForeignApi()) {
            lastError = "JDK does not expose java.lang.foreign; use JDK 21+ with native access enabled.";
            return false;
        }

        try {
            panama = Panama.load();
            verifyAbi(panama);
            arena = panama.openArena();
            sceneHandleSlot = panama.allocate(arena, ADDRESS_SIZE, ADDRESS_SIZE);
            commandSegment = panama.allocate(arena, COMMAND_STRUCT_SIZE, 8);
            panama.rendererSetAssetRoot.invoke(panama.allocateUtf8String(arena, resolveAssetRoot()));

            rendererSegment = panama.rendererInstance.invoke();
            if (panama.isNullAddress(rendererSegment)) {
                lastError = "rcvulkand rendererInstance returned null";
                close();
                return false;
            }
            sceneSegment = createScene();

            opened = true;
            lastError = "";
            return true;
        } catch (Throwable t) {
            lastError = message(t);
            close();
            return false;
        }
    }

    boolean render(RenderFrame frame) {
        if (!opened) {
            return false;
        }

        try {
            if (sceneSegment == null) {
                sceneSegment = createScene();
            }
            applyClear(sceneSegment);
            applyBeginFrame(sceneSegment, frame);

            for (RobotSnapshot robot : frame.getRobotsList()) {
                applyRobot(sceneSegment, robot);
            }
            for (BulletSnapshot bullet : frame.getBulletsList()) {
                applyBullet(sceneSegment, bullet);
            }

            Object frameSegment = panama.getFrame.invoke(sceneSegment, rendererSegment);
            readNativeFrame(frameSegment);
            lastError = "";
            return true;
        } catch (Throwable t) {
            lastError = message(t);
            return false;
        }
    }

    void close() {
        if (sceneSegment != null && panama != null) {
            try {
                panama.sceneDestroy.invoke(sceneSegment);
            } catch (Throwable ignored) {
            }
        }
        if (rendererSegment != null && panama != null) {
            try {
                panama.rendererDestroy.invoke(rendererSegment);
            } catch (Throwable ignored) {
            }
        }
        if (arena != null && panama != null) {
            try {
                panama.closeArena(arena);
            } catch (Throwable ignored) {
            }
        }
        sceneSegment = null;
        rendererSegment = null;
        sceneHandleSlot = null;
        commandSegment = null;
        frameImage = null;
        framePixels = null;
        arena = null;
        opened = false;
    }

    BufferedImage getFrameImage() {
        return frameImage;
    }

    String getLastError() {
        return lastError;
    }

    private static void verifyAbi(Panama panama) throws Throwable {
        int abiVersion = ((Integer) panama.abiVersion.invoke()).intValue();
        if (abiVersion != ABI_VERSION) {
            throw new IllegalStateException("rcvulkand ABI version mismatch; Java=" + ABI_VERSION
                    + " native=" + abiVersion);
        }
        verifySize("rcvulkandSceneCommand", COMMAND_STRUCT_SIZE,
                ((Integer) panama.sizeofSceneCommand.invoke()).intValue());
        verifySize("rcvulkandFrame", FRAME_STRUCT_SIZE,
                ((Integer) panama.sizeofFrame.invoke()).intValue());
    }

    private static void verifySize(String name, long expected, int actual) {
        if (actual != expected) {
            throw new IllegalStateException(name + " size mismatch; Java=" + expected + " native=" + actual);
        }
    }

    private Object createScene() throws Throwable {
        panama.sceneCreate.invoke(sceneHandleSlot);
        Object sceneSegment = panama.getAddress(sceneHandleSlot, 0);
        if (panama.isNullAddress(sceneSegment)) {
            throw new IllegalStateException("rcvulkand sceneCreate returned null");
        }
        return sceneSegment;
    }

    private void applyBeginFrame(Object sceneSegment, RenderFrame frame) throws Throwable {
        beginCommand(CMD_BEGIN_FRAME);
        setI(0, frame.getRound());
        setI(1, frame.getTurn());
        setI(2, frame.getBattlefieldWidth());
        setI(3, frame.getBattlefieldHeight());
        setI(4, frame.getViewWidth());
        setI(5, frame.getViewHeight());
        panama.sceneApply.invoke(sceneSegment, commandSegment);
    }

    private void applyClear(Object sceneSegment) throws Throwable {
        beginCommand(CMD_CLEAR);
        panama.sceneApply.invoke(sceneSegment, commandSegment);
    }

    private void applyRobot(Object sceneSegment, RobotSnapshot robot) throws Throwable {
        if (robot.getState() == ROBOT_STATE_DEAD) {
            return;
        }

        beginCommand(CMD_ADD_ROBOT);
        setI(2, robot.getBodyColor());
        setD(0, robot.getX());
        setD(1, robot.getY());
        setD(2, nativeHeadingDegrees(robot.getBodyHeading()));
        setD(3, nativeHeadingDegrees(robot.getGunHeading()));
        setD(4, nativeHeadingDegrees(robot.getRadarHeading()));
        panama.sceneApply.invoke(sceneSegment, commandSegment);
    }

    private void applyBullet(Object sceneSegment, BulletSnapshot bullet) throws Throwable {
        if (!isActiveBullet(bullet)) {
            return;
        }

        beginCommand(CMD_ADD_BULLET);
        setI(2, bullet.getColor());
        setD(0, bullet.getPaintX());
        setD(1, bullet.getPaintY());
        setD(3, bullet.getPower());
        panama.sceneApply.invoke(sceneSegment, commandSegment);
    }

    private void readNativeFrame(Object frameAddress) throws Exception {
        if (panama.isNullAddress(frameAddress)) {
            throw new IllegalStateException("rcvulkand getFrame returned null");
        }

        Object frameSegment = panama.reinterpret(frameAddress, FRAME_STRUCT_SIZE);
        int width = panama.getInt(frameSegment, FRAME_WIDTH_OFFSET);
        int height = panama.getInt(frameSegment, FRAME_HEIGHT_OFFSET);
        int stride = panama.getInt(frameSegment, FRAME_STRIDE_OFFSET);
        int format = panama.getInt(frameSegment, FRAME_FORMAT_OFFSET);
        Object pixelsAddress = panama.getAddress(frameSegment, FRAME_PIXELS_OFFSET);

        if (width <= 0 || height <= 0) {
            throw new IllegalStateException("rcvulkand returned an empty frame");
        }
        if (format != FRAME_FORMAT_BGRA8) {
            throw new IllegalStateException("rcvulkand returned unsupported frame format " + format);
        }
        if (stride < width * 4) {
            throw new IllegalStateException("rcvulkand returned invalid frame stride " + stride);
        }
        if (panama.isNullAddress(pixelsAddress)) {
            throw new IllegalStateException("rcvulkand returned null frame pixels");
        }

        Object pixelsSegment = panama.reinterpret(pixelsAddress, (long) stride * height);
        ByteBuffer pixels = panama.asByteBuffer(pixelsSegment).order(ByteOrder.LITTLE_ENDIAN);
        ensureFrameImage(width, height);

        IntBuffer ints = pixels.asIntBuffer();
        if (stride == width * 4) {
            ints.get(framePixels, 0, width * height);
        } else {
            int rowStride = stride / 4;
            for (int y = 0; y < height; y++) {
                ints.position(y * rowStride);
                ints.get(framePixels, y * width, width);
            }
        }
    }

    private void ensureFrameImage(int width, int height) {
        if (frameImage != null && frameImage.getWidth() == width && frameImage.getHeight() == height) {
            return;
        }
        frameImage = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        framePixels = ((DataBufferInt) frameImage.getRaster().getDataBuffer()).getData();
    }

    private void beginCommand(int op) throws Exception {
        panama.setInt(commandSegment, COMMAND_OP_OFFSET, op);
        panama.setInt(commandSegment, COMMAND_TARGET_OFFSET, 0);
        panama.setInt(commandSegment, COMMAND_ID_OFFSET, 0);
        panama.setInt(commandSegment, COMMAND_FLAGS_OFFSET, 0);
        for (int i = 0; i < 8; i++) {
            panama.setInt(commandSegment, COMMAND_I_OFFSET + 4L * i, 0);
            panama.setFloat(commandSegment, COMMAND_F_OFFSET + 4L * i, 0.0f);
            panama.setDouble(commandSegment, COMMAND_D_OFFSET + 8L * i, 0.0);
        }
    }

    private void setI(int index, int value) throws Exception {
        panama.setInt(commandSegment, COMMAND_I_OFFSET + 4L * index, value);
    }

    private void setD(int index, double value) throws Exception {
        panama.setDouble(commandSegment, COMMAND_D_OFFSET + 8L * index, value);
    }

    private static boolean isActiveBullet(BulletSnapshot bullet) {
        int state = bullet.getState();
        return state == BULLET_STATE_FIRED || state == BULLET_STATE_MOVING;
    }

    private static double nativeHeadingDegrees(double robocodeHeadingRadians) {
        return Math.toDegrees(robocodeHeadingRadians);
    }

    private static String resolveAssetRoot() {
        String explicit = System.getProperty("render.pipeline.panama.vulkan.assetRoot");
        if (explicit != null && explicit.length() > 0) {
            return explicit;
        }

        String[] dirs = new String[] {
                "rcvulkand",
                ".",
                "..\\rcvulkand",
                "..\\rcvulkand\\build-mingw",
                "..\\rcvulkand\\build-default",
                "..\\..\\rcvulkand",
                "..\\..\\rcvulkand\\build-mingw",
                "..\\..\\rcvulkand\\build-default"
        };
        for (String dir : dirs) {
            Path candidate = Paths.get(dir);
            if (hasRcvulkandAssets(candidate)) {
                return candidate.resolve("armpincer").toAbsolutePath().normalize().toString();
            }
        }
        return Paths.get("rcvulkand", "armpincer").toString();
    }

    private static boolean hasRcvulkandAssets(Path candidate) {
        return Files.exists(candidate.resolve("armpincer").resolve("armpincer.glb"))
                && Files.exists(candidate.resolve("shaders").resolve("shader.spv"));
    }

    private static boolean hasForeignApi() {
        if (javaMajorVersion() < 21) {
            return false;
        }
        try {
            Class.forName("java.lang.foreign.Linker");
            Class.forName("java.lang.foreign.MemorySegment");
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    private static int javaMajorVersion() {
        String version = System.getProperty("java.specification.version", "0");
        if (version.startsWith("1.")) {
            version = version.substring(2);
        }
        int dot = version.indexOf('.');
        if (dot >= 0) {
            version = version.substring(0, dot);
        }
        try {
            return Integer.parseInt(version);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String message(Throwable t) {
        return t.getMessage() == null ? t.getClass().getName() : t.getMessage();
    }

    private static final class Panama {
        final Object addressLayout;
        final Object intLayout;
        final Object floatLayout;
        final Object doubleLayout;
        final MethodHandle abiVersion;
        final MethodHandle sizeofSceneCommand;
        final MethodHandle sizeofFrame;
        final MethodHandle sceneCreate;
        final MethodHandle sceneApply;
        final MethodHandle sceneDestroy;
        final MethodHandle rendererSetAssetRoot;
        final MethodHandle rendererInstance;
        final MethodHandle getFrame;
        final MethodHandle rendererDestroy;
        final Method allocate;
        final Method allocateUtf8String;
        final Method setInt;
        final Method setFloat;
        final Method setDouble;
        final Method getInt;
        final Method getAddress;
        final Method reinterpret;
        final Method asByteBuffer;
        final Method address;
        final Method arenaClose;

        private Panama(Object addressLayout, Object intLayout, Object floatLayout, Object doubleLayout,
                       MethodHandle abiVersion, MethodHandle sizeofSceneCommand, MethodHandle sizeofFrame,
                       MethodHandle sceneCreate, MethodHandle sceneApply, MethodHandle sceneDestroy,
                       MethodHandle rendererSetAssetRoot, MethodHandle rendererInstance, MethodHandle getFrame,
                       MethodHandle rendererDestroy, Method allocate, Method allocateUtf8String, Method setInt,
                       Method setFloat, Method setDouble, Method getInt, Method getAddress, Method reinterpret,
                       Method asByteBuffer, Method address, Method arenaClose) {
            this.addressLayout = addressLayout;
            this.intLayout = intLayout;
            this.floatLayout = floatLayout;
            this.doubleLayout = doubleLayout;
            this.abiVersion = abiVersion;
            this.sizeofSceneCommand = sizeofSceneCommand;
            this.sizeofFrame = sizeofFrame;
            this.sceneCreate = sceneCreate;
            this.sceneApply = sceneApply;
            this.sceneDestroy = sceneDestroy;
            this.rendererSetAssetRoot = rendererSetAssetRoot;
            this.rendererInstance = rendererInstance;
            this.getFrame = getFrame;
            this.rendererDestroy = rendererDestroy;
            this.allocate = allocate;
            this.allocateUtf8String = allocateUtf8String;
            this.setInt = setInt;
            this.setFloat = setFloat;
            this.setDouble = setDouble;
            this.getInt = getInt;
            this.getAddress = getAddress;
            this.reinterpret = reinterpret;
            this.asByteBuffer = asByteBuffer;
            this.address = address;
            this.arenaClose = arenaClose;
        }

        static Panama load() throws Exception {
            Class<?> linkerClass = Class.forName("java.lang.foreign.Linker");
            Class<?> symbolLookupClass = Class.forName("java.lang.foreign.SymbolLookup");
            Class<?> functionDescriptorClass = Class.forName("java.lang.foreign.FunctionDescriptor");
            Class<?> memoryLayoutClass = Class.forName("java.lang.foreign.MemoryLayout");
            Class<?> valueLayoutClass = Class.forName("java.lang.foreign.ValueLayout");
            Class<?> addressLayoutClass = Class.forName("java.lang.foreign.AddressLayout");
            Class<?> arenaClass = Class.forName("java.lang.foreign.Arena");
            Class<?> memorySegmentClass = Class.forName("java.lang.foreign.MemorySegment");

            Object linker = linkerClass.getMethod("nativeLinker").invoke(null);
            Object globalArena = arenaClass.getMethod("global").invoke(null);
            Object lookup = symbolLookupClass.getMethod("libraryLookup", String.class, arenaClass)
                    .invoke(null, resolveBridgeLibrary(), globalArena);

            Object addressLayout = staticField(valueLayoutClass, "ADDRESS");
            Object intLayout = staticField(valueLayoutClass, "JAVA_INT");
            Object floatLayout = staticField(valueLayoutClass, "JAVA_FLOAT");
            Object doubleLayout = staticField(valueLayoutClass, "JAVA_DOUBLE");

            Method descriptorOf = functionDescriptorClass.getMethod("of", memoryLayoutClass,
                    Class.forName("[Ljava.lang.foreign.MemoryLayout;"));
            Method descriptorOfVoid = functionDescriptorClass.getMethod("ofVoid",
                    Class.forName("[Ljava.lang.foreign.MemoryLayout;"));
            Method downcallHandle = linkerClass.getMethod("downcallHandle", memorySegmentClass,
                    functionDescriptorClass, Class.forName("[Ljava.lang.foreign.Linker$Option;"));
            Method find = symbolLookupClass.getMethod("find", String.class);

            MethodHandle abiVersion = downcall(memoryLayoutClass, linker, lookup, find, descriptorOf,
                    downcallHandle, "rcvulkand_abi_version", intLayout);
            MethodHandle sizeofSceneCommand = downcall(memoryLayoutClass, linker, lookup, find, descriptorOf,
                    downcallHandle, "rcvulkand_sizeof_scene_command", intLayout);
            MethodHandle sizeofFrame = downcall(memoryLayoutClass, linker, lookup, find, descriptorOf,
                    downcallHandle, "rcvulkand_sizeof_frame", intLayout);
            MethodHandle sceneCreate = downcallVoid(memoryLayoutClass, linker, lookup, find, descriptorOfVoid,
                    downcallHandle, "sceneCreate", addressLayout);
            MethodHandle sceneApply = downcallVoid(memoryLayoutClass, linker, lookup, find, descriptorOfVoid,
                    downcallHandle, "sceneApply", addressLayout, addressLayout);
            MethodHandle sceneDestroy = downcallVoid(memoryLayoutClass, linker, lookup, find, descriptorOfVoid,
                    downcallHandle, "sceneDestroy", addressLayout);
            MethodHandle rendererSetAssetRoot = downcallVoid(memoryLayoutClass, linker, lookup, find,
                    descriptorOfVoid, downcallHandle, "rendererSetAssetRoot", addressLayout);
            MethodHandle rendererInstance = downcall(memoryLayoutClass, linker, lookup, find, descriptorOf,
                    downcallHandle, "rendererInstance", addressLayout);
            MethodHandle getFrame = downcall(memoryLayoutClass, linker, lookup, find, descriptorOf,
                    downcallHandle, "getFrame", addressLayout, addressLayout, addressLayout);
            MethodHandle rendererDestroy = downcallVoid(memoryLayoutClass, linker, lookup, find, descriptorOfVoid,
                    downcallHandle, "rendererDestroy", addressLayout);

            Method allocate = arenaClass.getMethod("allocate", long.class, long.class);
            Method allocateUtf8String = arenaClass.getMethod("allocateUtf8String", String.class);
            Method setInt = memorySegmentClass.getMethod("set",
                    Class.forName("java.lang.foreign.ValueLayout$OfInt"), long.class, int.class);
            Method setFloat = memorySegmentClass.getMethod("set",
                    Class.forName("java.lang.foreign.ValueLayout$OfFloat"), long.class, float.class);
            Method setDouble = memorySegmentClass.getMethod("set",
                    Class.forName("java.lang.foreign.ValueLayout$OfDouble"), long.class, double.class);
            Method getInt = memorySegmentClass.getMethod("get",
                    Class.forName("java.lang.foreign.ValueLayout$OfInt"), long.class);
            Method getAddress = memorySegmentClass.getMethod("get", addressLayoutClass, long.class);
            Method reinterpret = memorySegmentClass.getMethod("reinterpret", long.class);
            Method asByteBuffer = memorySegmentClass.getMethod("asByteBuffer");
            Method addressMethod = memorySegmentClass.getMethod("address");
            Method closeArena = arenaClass.getMethod("close");

            return new Panama(addressLayout, intLayout, floatLayout, doubleLayout,
                    abiVersion, sizeofSceneCommand, sizeofFrame, sceneCreate, sceneApply, sceneDestroy,
                    rendererSetAssetRoot, rendererInstance, getFrame, rendererDestroy, allocate,
                    allocateUtf8String, setInt, setFloat, setDouble, getInt, getAddress, reinterpret,
                    asByteBuffer, addressMethod, closeArena);
        }

        Object openArena() throws Exception {
            Class<?> arenaClass = Class.forName("java.lang.foreign.Arena");
            return arenaClass.getMethod("ofConfined").invoke(null);
        }

        Object allocate(Object targetArena, long bytes, long alignment) throws Exception {
            return allocate.invoke(targetArena, bytes, alignment);
        }

        Object allocateUtf8String(Object targetArena, String value) throws Exception {
            return allocateUtf8String.invoke(targetArena, value);
        }

        void closeArena(Object targetArena) throws Exception {
            arenaClose.invoke(targetArena);
        }

        void setInt(Object segment, long offset, int value) throws Exception {
            setInt.invoke(segment, intLayout, offset, value);
        }

        void setFloat(Object segment, long offset, float value) throws Exception {
            setFloat.invoke(segment, floatLayout, offset, value);
        }

        void setDouble(Object segment, long offset, double value) throws Exception {
            setDouble.invoke(segment, doubleLayout, offset, value);
        }

        int getInt(Object segment, long offset) throws Exception {
            return ((Integer) getInt.invoke(segment, intLayout, offset)).intValue();
        }

        Object getAddress(Object segment, long offset) throws Exception {
            return getAddress.invoke(segment, addressLayout, offset);
        }

        Object reinterpret(Object segment, long byteSize) throws Exception {
            return reinterpret.invoke(segment, byteSize);
        }

        ByteBuffer asByteBuffer(Object segment) throws Exception {
            return (ByteBuffer) asByteBuffer.invoke(segment);
        }

        boolean isNullAddress(Object segment) throws Exception {
            return segment == null || ((Long) address.invoke(segment)).longValue() == 0;
        }

        private static MethodHandle downcall(Class<?> memoryLayoutClass, Object linker, Object lookup,
                                             Method find, Method descriptorOf, Method downcallHandle,
                                             String symbolName, Object returnLayout, Object... args)
                throws Exception {
            Object symbol = findSymbol(lookup, find, symbolName);
            Object descriptor = descriptorOf.invoke(null, returnLayout, layoutArray(memoryLayoutClass, args));
            return (MethodHandle) downcallHandle.invoke(linker, symbol, descriptor, emptyOptions());
        }

        private static MethodHandle downcallVoid(Class<?> memoryLayoutClass, Object linker, Object lookup,
                                                 Method find, Method descriptorOfVoid, Method downcallHandle,
                                                 String symbolName, Object... args) throws Exception {
            Object symbol = findSymbol(lookup, find, symbolName);
            Object descriptor = descriptorOfVoid.invoke(null, layoutArray(memoryLayoutClass, args));
            return (MethodHandle) downcallHandle.invoke(linker, symbol, descriptor, emptyOptions());
        }

        private static Object layoutArray(Class<?> memoryLayoutClass, Object[] layouts) {
            Object array = Array.newInstance(memoryLayoutClass, layouts.length);
            for (int i = 0; i < layouts.length; i++) {
                Array.set(array, i, layouts[i]);
            }
            return array;
        }

        private static Object findSymbol(Object lookup, Method find, String symbolName) throws Exception {
            Object optional = find.invoke(lookup, symbolName);
            Method orElseThrow = optional.getClass().getMethod("orElseThrow");
            return orElseThrow.invoke(optional);
        }

        private static Object emptyOptions() throws Exception {
            Class<?> optionClass = Class.forName("java.lang.foreign.Linker$Option");
            return Array.newInstance(optionClass, 0);
        }

        private static Object staticField(Class<?> owner, String name) throws Exception {
            Field field = owner.getField(name);
            return field.get(null);
        }

        private static String resolveBridgeLibrary() {
            String explicit = System.getProperty("render.pipeline.panama.vulkan.library");
            if (explicit != null && explicit.length() > 0) {
                return explicit;
            }

            String[] names = new String[] { "rcvulkand.dll", "librcvulkand.dll" };
            String[] dirs = new String[] {
                    ".",
                    "rcvulkand",
                    "..\\rcvulkand\\build-mingw",
                    "..\\rcvulkand\\build-default",
                    "..\\..\\rcvulkand\\build-mingw",
                    "..\\..\\rcvulkand\\build-default"
            };

            for (String dir : dirs) {
                for (String name : names) {
                    Path candidate = Paths.get(dir, name);
                    if (Files.exists(candidate)) {
                        return candidate.toAbsolutePath().normalize().toString();
                    }
                }
            }

            return "rcvulkand.dll";
        }
    }
}

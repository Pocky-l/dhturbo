package com.pockyl.dhturbo.mixin;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.service.MixinService;

import com.pockyl.dhturbo.platform.LoaderInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Applies the Distant Horizons mixins only when Distant Horizons is installed (it is optional for the game test
 * server) and only when DH still has what they hook into.
 * <p>
 * The mixins target DH internals, which change between DH versions. Injectors are optional ({@code defaultRequire 0}),
 * but a missing shadowed field or method would crash the game when the class loads. So before a mixin is applied, the
 * target's bytecode is checked for every member the mixin uses (and, for the plant colour hooks, the number of call
 * sites their ordinals count on); a mixin whose requirements are not met is skipped with a warning naming the feature
 * that is off. Mixins that work together are skipped together.
 */
public final class DhMixinPlugin implements IMixinConfigPlugin {
    private static final Logger LOGGER = LoggerFactory.getLogger("dhturbo");
    private static final boolean DISTANT_HORIZONS = LoaderInfo.INSTANCE.isModLoaded("distanthorizons");

    /** Something a mixin needs in its target class. */
    private record Requirement(String member, String callee, int calls, Boolean isStatic) {
        static Requirement member(String name) {
            return new Requirement(name, null, 0, null);
        }

        /** {@code calls} invocations of {@code callee} inside method {@code member}. */
        static Requirement calls(String method, String callee, int calls) {
            return new Requirement(method, callee, calls, null);
        }

        /** A method that is static, or not: an injector's handler must match it. */
        static Requirement method(String name, boolean isStatic) {
            return new Requirement(name, null, 0, isStatic);
        }
    }

    private record Hook(String target, String feature, List<Requirement> requirements, List<String> needs) {
    }

    private static final Map<String, Hook> HOOKS = Map.ofEntries(
            Map.entry("AbstractLodRequestStateMixin", new Hook("com.seibel.distanthorizons.core.generation.queues.AbstractLodRequestState",
                    "client-side generation in multiplayer",
                    List.of(Requirement.member("<init>"), Requirement.member("dhLevel"), Requirement.member("retrievalQueue")),
                    List.of("DhClientLevelMixin"))),
            Map.entry("DhClientLevelMixin", new Hook("com.seibel.distanthorizons.core.level.DhClientLevel",
                    "client-side generation in multiplayer",
                    List.of(Requirement.member("shouldDoWorldGen"), Requirement.member("networkState"),
                            Requirement.member("levelWrapper"), Requirement.member("clientside")),
                    List.of("AbstractLodRequestStateMixin"))),
            Map.entry("RemoteFullDataSourceProviderMixin", new Hook("com.seibel.distanthorizons.core.file.fullDatafile.RemoteFullDataSourceProvider",
                    "client-side generation in multiplayer",
                    List.of(Requirement.member("isRetrievalAllowed")),
                    List.of())),
            Map.entry("FullDataSourceV2Mixin", new Hook("com.seibel.distanthorizons.core.dataObjects.fullData.sources.FullDataSourceV2",
                    "keeping coarse terrain while finer tiles generate",
                    List.of(Requirement.member("updateFromOneBelowDetailLevel"), Requirement.member("getPos"),
                            Requirement.member("dataPoints"), Requirement.member("columnGenerationSteps"),
                            Requirement.member("columnWorldCompressionMode")),
                    List.of("FullDataSourceProviderV2LevelMixin"))),
            Map.entry("FullDataSourceProviderV2LevelMixin", new Hook("com.seibel.distanthorizons.core.file.fullDatafile.V2.FullDataSourceProviderV2",
                    "keeping coarse terrain while finer tiles generate",
                    List.of(Requirement.member("get"), Requirement.member("level")),
                    List.of("FullDataSourceV2Mixin"))),
            Map.entry("FullDataToRenderDataTransformerMixin", new Hook("com.seibel.distanthorizons.core.dataObjects.transformers.FullDataToRenderDataTransformer",
                    "soft plant colours",
                    List.of(Requirement.calls("setRenderColumnView", "getBlockColor", 4),
                            Requirement.calls("setRenderColumnView", "setAlpha", 2),
                            Requirement.calls("setRenderColumnView", "getMaterialId", 2)),
                    List.of())),
            Map.entry("FullDataToRenderDataTransformerV34Mixin", new Hook("com.seibel.distanthorizons.core.dataObjects.transformers.FullDataToRenderDataTransformer",
                    "soft plant colours",
                    List.of(Requirement.calls("setRenderColumnView", "getBlockColor", 6),
                            Requirement.calls("setRenderColumnView", "setAlpha", 2),
                            Requirement.calls("setRenderColumnView", "getMaterialId", 2)),
                    List.of())),
            Map.entry("LodQuadTreeMixin", new Hook("com.seibel.distanthorizons.core.render.QuadTree.LodQuadTree",
                    "no vanishing terrain while LODs change detail",
                    List.of(Requirement.member("onDesiredDetailLevel"), Requirement.member("tickNodeHolder"),
                            Requirement.member("updateAllRenderSections"), Requirement.member("calcExpectedDetailLevel"),
                            Requirement.member("onDetailLevelTooLow"),
                            Requirement.member("missingGenerationPosSet"), Requirement.member("queuedGenerationPosSet"),
                            Requirement.member("queueThreadRunningRef"), Requirement.member("fullDataSourceProvider"),
                            Requirement.member("blockRenderDistanceDiameter"), Requirement.member("level"),
                            Requirement.member("minRootRenderDetailLevel"), Requirement.member("queuePosToReload"),
                            Requirement.member("sectionsToReload"), Requirement.member("requeueAllRetrievalTasksRef"),
                            Requirement.member("close"), Requirement.member("startQueuedRetrievalTasks")),
                    List.of("LodRenderSectionMixin", "QuadTreeTickNodeHolderMixin"))),
            Map.entry("LodQuadTreeRequestMixin", new Hook("com.seibel.distanthorizons.core.render.QuadTree.LodQuadTree",
                    "requests going on while the horizon fills",
                    List.of(Requirement.method("threadPoolCanAcceptWorldGenTasks", true)),
                    List.of("LodQuadTreeMixin"))),
            Map.entry("LodQuadTreeRequestV341Mixin", new Hook("com.seibel.distanthorizons.core.render.QuadTree.LodQuadTree",
                    "requests going on while the horizon fills",
                    List.of(Requirement.method("threadPoolCanAcceptWorldGenTasks", false)),
                    List.of("LodQuadTreeMixin"))),
            Map.entry("LodRenderSectionMixin", new Hook("com.seibel.distanthorizons.core.render.QuadTree.LodRenderSection",
                    "no vanishing terrain while LODs change detail",
                    List.of(Requirement.member("getAndBuildRenderData"), Requirement.member("pos"),
                            Requirement.member("fullDataSourceProvider")),
                    List.of("LodQuadTreeMixin"))),
            Map.entry("WorldGenerationQueueMixin", new Hook("com.seibel.distanthorizons.core.generation.queues.WorldGenerationQueue",
                    "more tiles under way at a time",
                    List.of(Requirement.member("isGeneratorBusy"), Requirement.member("generator"),
                            Requirement.member("startAndSetTargetPos"),
                            Requirement.member("inProgressGenTasksByLodPos")),
                    List.of())),
            Map.entry("FullDataSourceProviderV2Mixin", new Hook("com.seibel.distanthorizons.core.file.fullDatafile.V2.FullDataSourceProviderV2",
                    "no walls where the detail level changes",
                    List.of(Requirement.member("getAdjForDirection"), Requirement.member("level")),
                    List.of())),
            Map.entry("DhLightingEngineMixin", new Hook("com.seibel.distanthorizons.core.generation.DhLightingEngine",
                    "faster lighting of stored tiles",
                    List.of(Requirement.method("recursivelyLightAdjacentDataPoints", false),
                            Requirement.member("bakeDataSourceSkyLight")),
                    List.of())),
            Map.entry("StableLightPosStackMixin", new Hook(
                    "com.seibel.distanthorizons.core.generation.DhLightingEngine$StableLightPosStack",
                    "less memory for lighting chunks",
                    List.of(Requirement.method("<init>", false)), List.of())),
            Map.entry("GeneratedFullDataSourceProviderMixin", new Hook(
                    "com.seibel.distanthorizons.core.file.fullDatafile.GeneratedFullDataSourceProvider",
                    "distant terrain goes on while chunks wait",
                    List.of(Requirement.calls("canQueueRetrievalNow", "getTotalQueuedCount", 1)), List.of())),
            Map.entry("ChunkUpdateQueueManagerMixin", new Hook(
                    "com.seibel.distanthorizons.core.api.internal.chunkUpdating.ChunkUpdateQueueManager",
                    "a core less for waiting chunks",
                    List.of(Requirement.method("processQueue", false), Requirement.method("getQueuedCount", false),
                            Requirement.member("preUpdateQueue")), List.of())),
            Map.entry("PriorityTaskPickerMixin", new Hook("com.seibel.distanthorizons.core.util.threading.PriorityTaskPicker",
                    "cores for the game while distant terrain loads",
                    List.of(Requirement.method("startNextTask", false), Requirement.calls("startNextTask", "intValue", 1)),
                    List.of())),
            Map.entry("RenderThreadTaskHandlerMixin", new Hook("com.seibel.distanthorizons.core.render.RenderThreadTaskHandler",
                    "smooth frames while distant terrain loads",
                    List.of(Requirement.method("runRenderThreadTasks", false)),
                    List.of())),
            Map.entry("RenderUtilMixin", new Hook("com.seibel.distanthorizons.core.util.RenderUtil",
                    "ground under the player until chunks load",
                    List.of(Requirement.method("getNearClipPlaneInBlocks", true)),
                    List.of())),
            Map.entry("ServerLodRequestStateMixin", new Hook("com.seibel.distanthorizons.core.level.ServerLevelModule$LodRequestState",
                    "waiting for the generator when a level starts",
                    List.of(Requirement.member("createRetrievalQueue")),
                    List.of())),
            Map.entry("RenderDataPointReducingListMixin", new Hook("com.seibel.distanthorizons.core.util.RenderDataPointReducingList",
                    "no pillars under floating structures",
                    List.of(Requirement.method("forceBottomToMerge", false),
                            Requirement.calls("removeLeastImportantSegments", "getLower", 1), Requirement.member("getSizeWithoutAir"),
                            Requirement.member("getLowest"), Requirement.member("getHigher"), Requirement.member("getLower"),
                            Requirement.member("getMinY"), Requirement.member("getSize"), Requirement.member("isIndexVisible"),
                            Requirement.member("setMinY"), Requirement.member("resortSize"), Requirement.member("remove")),
                    List.of())),
            Map.entry("QuadTreeTickNodeHolderMixin", new Hook("com.seibel.distanthorizons.core.render.QuadTree.QuadTreeTickNodeHolder",
                    "no vanishing terrain while LODs change detail",
                    List.of(Requirement.member("getWorldGenNodesNearToFar"), Requirement.member("clear")),
                    List.of("LodQuadTreeMixin")))
    );

    /**
     * Versions of one hook for different DH versions: a version that does not match is skipped without a warning when
     * another one does.
     */
    private static final Map<String, String> OTHER_VERSION = Map.of(
            "FullDataToRenderDataTransformerMixin", "FullDataToRenderDataTransformerV34Mixin",
            "FullDataToRenderDataTransformerV34Mixin", "FullDataToRenderDataTransformerMixin",
            "LodQuadTreeRequestMixin", "LodQuadTreeRequestV341Mixin",
            "LodQuadTreeRequestV341Mixin", "LodQuadTreeRequestMixin");

    /**
     * Mixins that fix something only some DH versions have: skipped without a warning when the target lacks it (DH 3.3
     * has no {@code isRetrievalAllowed} to fix).
     */
    private static final Set<String> ONLY_WHERE_NEEDED = Set.of("RemoteFullDataSourceProviderMixin");

    /** Per mixin: missing requirements, empty when it can be applied. */
    private static final Map<String, List<String>> MISSING = new ConcurrentHashMap<>();

    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (targetClassName.startsWith("net.minecraft.")) {
            // Hooks into vanilla (structures on the virtual level) do not depend on Distant Horizons.
            return true;
        }
        if (!DISTANT_HORIZONS) {
            return false;
        }
        String mixin = mixinClassName.substring(mixinClassName.lastIndexOf('.') + 1);
        Hook hook = HOOKS.get(mixin);
        if (hook == null) {
            return true;
        }
        List<String> missing = new ArrayList<>(missing(mixin));
        for (String partner : hook.needs) {
            if (!missing(partner).isEmpty()) {
                missing.add("its partner " + partner);
            }
        }
        if (missing.isEmpty()) {
            if (LoaderInfo.INSTANCE.isDevelopment()) {
                LOGGER.info("DH Turbo hook {} matches Distant Horizons {}", mixin, dhVersion());
            }
            return true;
        }
        String otherVersion = OTHER_VERSION.get(mixin);
        if (otherVersion != null && missing(otherVersion).isEmpty() || ONLY_WHERE_NEEDED.contains(mixin)) {
            return false;
        }
        LOGGER.warn("Distant Horizons {} is not what DH Turbo was made for: {} is off ({} skipped, missing {})",
                dhVersion(), hook.feature, mixin, String.join(", ", missing));
        return false;
    }

    private static List<String> missing(String mixin) {
        return MISSING.computeIfAbsent(mixin, key -> {
            Hook hook = HOOKS.get(key);
            if (hook == null) {
                return List.of();
            }
            ClassNode node;
            try {
                node = MixinService.getService().getBytecodeProvider().getClassNode(hook.target);
            } catch (Exception e) {
                return List.of("class " + hook.target);
            }
            List<String> result = new ArrayList<>();
            for (Requirement requirement : hook.requirements) {
                if (requirement.isStatic != null) {
                    boolean found = node.methods.stream().anyMatch(method -> method.name.equals(requirement.member)
                            && ((method.access & Opcodes.ACC_STATIC) != 0) == requirement.isStatic);
                    if (!found) {
                        result.add((requirement.isStatic ? "static " : "instance ") + requirement.member);
                    }
                } else if (requirement.callee == null) {
                    boolean found = node.methods.stream().anyMatch(method -> method.name.equals(requirement.member))
                            || node.fields.stream().anyMatch(field -> field.name.equals(requirement.member));
                    if (!found) {
                        result.add(requirement.member);
                    }
                } else {
                    int calls = node.methods.stream().filter(method -> method.name.equals(requirement.member))
                            .mapToInt(method -> countCalls(method, requirement.callee)).sum();
                    if (calls != requirement.calls) {
                        result.add(requirement.calls + " calls of " + requirement.callee + " in " + requirement.member
                                + " (found " + calls + ")");
                    }
                }
            }
            return result;
        });
    }

    private static int countCalls(MethodNode method, String callee) {
        int calls = 0;
        for (AbstractInsnNode instruction : method.instructions) {
            if (instruction instanceof MethodInsnNode call && call.name.equals(callee)) {
                calls++;
            }
        }
        return calls;
    }

    private static String dhVersion() {
        return LoaderInfo.INSTANCE.modVersion("distanthorizons");
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }
}

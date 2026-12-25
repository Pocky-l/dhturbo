package com.pockyl.dhturbo.surface;

import com.pockyl.dhturbo.DhTurbo;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.data.worldgen.Pools;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.util.SequencedPriorityIterator;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.JigsawBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.JigsawBlockEntity;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.pools.EmptyPoolElement;
import net.minecraft.world.level.levelgen.structure.pools.FeaturePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.JigsawJunction;
import net.minecraft.world.level.levelgen.structure.pools.JigsawPlacement;
import net.minecraft.world.level.levelgen.structure.pools.LegacySinglePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.pools.alias.PoolAliasLookup;
import net.minecraft.world.level.levelgen.structure.templatesystem.LiquidSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.transformer.meta.MixinMerged;

import java.lang.reflect.AnnotatedElement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * Lays out jigsaw structures (villages, outposts, bastions, ...) exactly as vanilla's {@code JigsawPlacement.Placer}
 * does, piece for piece, at a small part of its cost.
 * <p>
 * Vanilla spends nearly all of a village (150 ms) on three things this class does differently:
 * <ul>
 *     <li>free space is a voxel shape that every piece is cut out of, and testing a piece joins two shapes. The space is
 *     only ever a box minus the boxes of the pieces in it, and everything lies on whole blocks, so it is kept as that
 *     list of boxes; vanilla's 0.25 block of slack turns the test into plain integer box intersection;</li>
 *     <li>the jigsaw blocks of a template are filtered, rotated and read from NBT for every try: here once per template
 *     and rotation ({@link Part});</li>
 *     <li>pools list a template as many times as its weight, and every copy is tried again after the first failed.
 *     The space did not change in between, so the copies only take their random numbers.</li>
 * </ul>
 * Every random number is drawn in vanilla's order, so the layout is the same. {@code JigsawPlacementMixin} hands the
 * work over, only on threads inside {@link #with}: the game's own generation never comes here. Vanilla's code runs when
 * another mod changed it ({@link #unchanged}) or the space is not a box minus the first piece.
 */
public final class JigsawAssembler {
    private static final ThreadLocal<JigsawAssembler> CURRENT = new ThreadLocal<>();
    private static final Rotation[] ROTATIONS = Rotation.values();
    private static final boolean VANILLA_PLACEMENT = unchanged(JigsawPlacement.class) && unchanged(JigsawBlock.class);
    private static final boolean VANILLA_SINGLE = unchanged(SinglePoolElement.class)
            && unchanged(LegacySinglePoolElement.class);

    /** What is known of each pool element; the elements belong to the world's registries, as this object does. */
    private final Map<StructurePoolElement, Part> parts = new ConcurrentHashMap<>();

    /** Runs {@code work} with jigsaw structures on this thread laid out by this assembler. */
    <T> T with(Callable<T> work) throws Exception {
        CURRENT.set(this);
        try {
            return work.call();
        } finally {
            CURRENT.remove();
        }
    }

    /**
     * Called in place of vanilla's {@code JigsawPlacement.addPieces} loop. Returns whether the pieces were added;
     * otherwise nothing was touched and vanilla goes on.
     */
    public static boolean assemble(RandomState randomState, int maxDepth, boolean useExpansionHack,
                                   ChunkGenerator chunkGenerator, StructureTemplateManager templates, LevelHeightAccessor level,
                                   RandomSource random, Registry<StructureTemplatePool> pools,
                                   PoolElementStructurePiece startPiece, List<PoolElementStructurePiece> pieces,
                                   VoxelShape free, PoolAliasLookup aliases, LiquidSettings liquidSettings) {
        JigsawAssembler assembler = CURRENT.get();
        if (assembler == null || !VANILLA_PLACEMENT) {
            return false;
        }
        Space space = Space.of(free, startPiece.getBoundingBox());
        if (space == null) {
            return false;
        }
        assembler.new Run(randomState, maxDepth, useExpansionHack, chunkGenerator, templates, level, random, pools, pieces,
                aliases, liquidSettings).run(startPiece, space);
        return true;
    }

    /**
     * Whether no other mod's mixin changed the class (or its nested classes). Mixin marks every member it merges; a
     * mod that changes how vanilla lays structures out must have its say here too, so then vanilla's code runs.
     */
    private static boolean unchanged(Class<?> type) {
        try {
            // The mod's root package: the loaders' modules have mixins of their own.
            String own = JigsawAssembler.class.getPackageName().replace(".surface", ".");
            Optional<String> foreign = Stream.concat(Stream.of(type), Arrays.stream(type.getDeclaredClasses()))
                    .<AnnotatedElement>flatMap(owner -> Stream.concat(Arrays.stream(owner.getDeclaredMethods()),
                            Arrays.stream(owner.getDeclaredFields())))
                    .map(member -> member.getAnnotation(MixinMerged.class))
                    .filter(merged -> merged != null && !merged.mixin().startsWith(own))
                    .map(MixinMerged::mixin).findFirst();
            foreign.ifPresent(mixin -> DhTurbo.LOGGER.info("{} changes {}: distant structures are laid out by the game's"
                    + " own, slower code", mixin, type.getSimpleName()));
            return foreign.isEmpty();
        } catch (RuntimeException | LinkageError e) {
            DhTurbo.LOGGER.info("Cannot tell whether {} was changed: distant structures are laid out by the game's own,"
                    + " slower code", type.getSimpleName(), e);
            return false;
        }
    }

    /** A box of blocks minus the boxes of the pieces placed in it. */
    private static final class Space {
        private final int minX;
        private final int minY;
        private final int minZ;
        private final int maxX;
        private final int maxY;
        private final int maxZ;
        /** Six coordinates per box, inclusive. */
        private int[] taken = new int[6 * 16];
        private int size;

        Space(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
            this.minX = minX;
            this.minY = minY;
            this.minZ = minZ;
            this.maxX = maxX;
            this.maxY = maxY;
            this.maxZ = maxZ;
        }

        Space(BoundingBox box) {
            this(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ());
        }

        /** The space of a shape that is its bounds minus the start piece's box, or null when it is anything else. */
        @Nullable
        static Space of(VoxelShape shape, BoundingBox start) {
            if (shape.isEmpty()) {
                return null;
            }
            AABB bounds = shape.bounds();
            BoundingBox outer = new BoundingBox((int) Math.round(bounds.minX), (int) Math.round(bounds.minY),
                    (int) Math.round(bounds.minZ), (int) Math.round(bounds.maxX) - 1, (int) Math.round(bounds.maxY) - 1,
                    (int) Math.round(bounds.maxZ) - 1);
            AABB hole = AABB.of(start);
            if (!AABB.of(outer).equals(bounds)) {
                return null;
            }
            double[] volumes = new double[2];
            shape.forAllBoxes((x0, y0, z0, x1, y1, z1) -> {
                volumes[0] += (x1 - x0) * (y1 - y0) * (z1 - z0);
                volumes[1] += common(hole, x0, y0, z0, x1, y1, z1);
            });
            double expected = bounds.getXsize() * bounds.getYsize() * bounds.getZsize()
                    - common(hole, bounds.minX, bounds.minY, bounds.minZ, bounds.maxX, bounds.maxY, bounds.maxZ);
            if (volumes[0] != expected || volumes[1] != 0) {
                return null;
            }
            Space space = new Space(outer);
            space.take(start);
            return space;
        }

        private static double common(AABB box, double x0, double y0, double z0, double x1, double y1, double z1) {
            return Math.max(0, Math.min(box.maxX, x1) - Math.max(box.minX, x0))
                    * Math.max(0, Math.min(box.maxY, y1) - Math.max(box.minY, y0))
                    * Math.max(0, Math.min(box.maxZ, z1) - Math.max(box.minZ, z0));
        }

        boolean fits(BoundingBox box) {
            int x0 = box.minX();
            int y0 = box.minY();
            int z0 = box.minZ();
            int x1 = box.maxX();
            int y1 = box.maxY();
            int z1 = box.maxZ();
            if (x0 < minX || y0 < minY || z0 < minZ || x1 > maxX || y1 > maxY || z1 > maxZ) {
                return false;
            }
            int[] boxes = taken;
            for (int i = 6 * size - 6; i >= 0; i -= 6) {
                if (x0 <= boxes[i + 3] && x1 >= boxes[i] && z0 <= boxes[i + 5] && z1 >= boxes[i + 2]
                        && y0 <= boxes[i + 4] && y1 >= boxes[i + 1]) {
                    return false;
                }
            }
            return true;
        }

        void take(BoundingBox box) {
            int at = 6 * size++;
            if (at == taken.length) {
                taken = Arrays.copyOf(taken, 2 * at);
            }
            taken[at] = box.minX();
            taken[at + 1] = box.minY();
            taken[at + 2] = box.minZ();
            taken[at + 3] = box.maxX();
            taken[at + 4] = box.maxY();
            taken[at + 5] = box.maxZ();
        }
    }

    /** A jigsaw block of a template, rotated, with what vanilla reads from its NBT for every comparison. */
    private static final class Jigsaw {
        final BlockPos pos;
        final Direction front;
        final Direction top;
        final boolean rollable;
        final String name;
        final String target;
        final int placementPriority;
        final int selectionPriority;
        private final String pool;
        /** Parsed when first needed: a malformed name only fails the structure that uses it. */
        @Nullable
        private ResourceKey<StructureTemplatePool> poolKey;

        Jigsaw(StructureTemplate.StructureBlockInfo info) {
            CompoundTag nbt = info.nbt();
            this.pos = info.pos();
            this.front = JigsawBlock.getFrontFacing(info.state());
            this.top = JigsawBlock.getTopFacing(info.state());
            this.rollable = JigsawBlockEntity.JointType.byName(nbt.getString("joint"))
                    .map(joint -> joint == JigsawBlockEntity.JointType.ROLLABLE)
                    .orElse(!front.getAxis().isHorizontal());
            this.name = nbt.getString("name");
            this.target = nbt.getString("target");
            this.placementPriority = nbt.getInt("placement_priority");
            this.selectionPriority = nbt.getInt("selection_priority");
            this.pool = nbt.getString("pool");
        }

        ResourceKey<StructureTemplatePool> poolKey() {
            ResourceKey<StructureTemplatePool> key = poolKey;
            if (key == null) {
                key = Pools.parseKey(pool);
                poolKey = key;
            }
            return key;
        }

        /** {@code JigsawBlock.canAttach}. */
        boolean attaches(Jigsaw other) {
            return front == other.front.getOpposite() && (rollable || top == other.top) && target.equals(other.name);
        }
    }

    /** The jigsaw blocks and the box of a pool element in one rotation, at the origin. */
    private static final class Rotated {
        private final Jigsaw[] jigsaws;
        final BoundingBox box;
        private final boolean prioritized;

        Rotated(Jigsaw[] jigsaws, BoundingBox box) {
            this.jigsaws = jigsaws;
            this.box = box;
            this.prioritized = Arrays.stream(jigsaws).anyMatch(jigsaw -> jigsaw.selectionPriority != 0);
        }

        /** Draws what {@link #shuffled} draws. */
        void skip(RandomSource random) {
            for (int j = jigsaws.length; j > 1; j--) {
                random.nextInt(j);
            }
        }

        /** The jigsaws in the order {@code SinglePoolElement.getShuffledJigsawBlocks} gives them. */
        Jigsaw[] shuffled(RandomSource random) {
            Jigsaw[] result = jigsaws.clone();
            for (int j = result.length; j > 1; j--) {
                int k = random.nextInt(j);
                Jigsaw swapped = result[j - 1];
                result[j - 1] = result[k];
                result[k] = swapped;
            }
            if (prioritized) {
                Arrays.sort(result, (a, b) -> Integer.compare(b.selectionPriority, a.selectionPriority));
            }
            return result;
        }
    }

    /**
     * A pool element. Templates and features of vanilla's own classes are read once per rotation; anything else (lists,
     * element types of mods, templates with several palettes, which pick one by position) is asked every time.
     */
    private static final class Part {
        final StructurePoolElement element;
        final boolean remembered;
        private final Rotated[] rotated = new Rotated[ROTATIONS.length];

        Part(StructurePoolElement element, StructureTemplateManager templates) {
            this.element = element;
            Class<?> type = element.getClass();
            boolean template = VANILLA_SINGLE && (type == SinglePoolElement.class || type == LegacySinglePoolElement.class);
            this.remembered = type == FeaturePoolElement.class
                    || template && palettes(((SinglePoolElement) element).getTemplate(templates)) <= 1;
        }

        private static int palettes(StructureTemplate template) {
            int[] count = new int[1];
            template.filterBlocks(BlockPos.ZERO, new StructurePlaceSettings() {
                @Override
                public StructureTemplate.Palette getRandomPalette(List<StructureTemplate.Palette> palettes, @Nullable BlockPos pos) {
                    count[0] = palettes.size();
                    return super.getRandomPalette(palettes, pos);
                }
            }, Blocks.JIGSAW, true);
            return count[0];
        }

        /** Only for remembered elements. */
        Rotated rotated(Rotation rotation, StructureTemplateManager templates) {
            Rotated result = rotated[rotation.ordinal()];
            if (result == null) {
                List<StructureTemplate.StructureBlockInfo> blocks = element instanceof SinglePoolElement single
                        ? single.getTemplate(templates).filterBlocks(BlockPos.ZERO,
                                new StructurePlaceSettings().setRotation(rotation), Blocks.JIGSAW, true)
                        // A feature has one jigsaw, nothing to shuffle.
                        : element.getShuffledJigsawBlocks(templates, BlockPos.ZERO, rotation, RandomSource.create(0));
                result = new Rotated(parse(blocks), element.getBoundingBox(templates, BlockPos.ZERO, rotation));
                rotated[rotation.ordinal()] = result;
            }
            return result;
        }

        static Jigsaw[] parse(List<StructureTemplate.StructureBlockInfo> blocks) {
            Jigsaw[] jigsaws = new Jigsaw[blocks.size()];
            for (int i = 0; i < jigsaws.length; i++) {
                jigsaws[i] = new Jigsaw(blocks.get(i));
            }
            return jigsaws;
        }
    }

    private record PieceState(PoolElementStructurePiece piece, Space free, int depth) {
    }

    /** One structure being laid out. */
    private final class Run {
        private final RandomState randomState;
        private final int maxDepth;
        private final boolean expansionHack;
        private final ChunkGenerator chunkGenerator;
        private final StructureTemplateManager templates;
        private final LevelHeightAccessor level;
        private final RandomSource random;
        private final Registry<StructureTemplatePool> pools;
        private final List<PoolElementStructurePiece> pieces;
        private final PoolAliasLookup aliases;
        private final LiquidSettings liquidSettings;
        private final SequencedPriorityIterator<PieceState> placing = new SequencedPriorityIterator<>();
        private final Map<StructurePoolElement, Part> known = new Reference2ObjectOpenHashMap<>();
        /** Per remembered element and rotation: height its jigsaws' pools may need above it (the expansion hack). */
        private final Reference2IntOpenHashMap<Rotated> expansions = new Reference2IntOpenHashMap<>();
        /** Rotations (a bit each) of the elements that did not fit at the jigsaw being filled. */
        private final Reference2IntOpenHashMap<Part> misfits = new Reference2IntOpenHashMap<>();

        Run(RandomState randomState, int maxDepth, boolean expansionHack, ChunkGenerator chunkGenerator,
            StructureTemplateManager templates, LevelHeightAccessor level, RandomSource random,
            Registry<StructureTemplatePool> pools, List<PoolElementStructurePiece> pieces, PoolAliasLookup aliases,
            LiquidSettings liquidSettings) {
            this.randomState = randomState;
            this.maxDepth = maxDepth;
            this.expansionHack = expansionHack;
            this.chunkGenerator = chunkGenerator;
            this.templates = templates;
            this.level = level;
            this.random = random;
            this.pools = pools;
            this.pieces = pieces;
            this.aliases = aliases;
            this.liquidSettings = liquidSettings;
            this.expansions.defaultReturnValue(-1);
        }

        void run(PoolElementStructurePiece startPiece, Space free) {
            placeChildren(startPiece, free, 0);
            while (placing.hasNext()) {
                PieceState next = placing.next();
                placeChildren(next.piece, next.free, next.depth);
            }
        }

        private Part part(StructurePoolElement element) {
            Part part = known.get(element);
            if (part == null) {
                part = parts.computeIfAbsent(element, key -> new Part(key, templates));
                known.put(element, part);
            }
            return part;
        }

        /** {@code Placer.tryPlacingChildren}: one piece on each jigsaw block of the piece, if any fits. */
        private void placeChildren(PoolElementStructurePiece piece, Space free, int depth) {
            Part part = part(piece.getElement());
            BlockPos origin = piece.getPosition();
            Jigsaw[] jigsaws;
            if (part.remembered) {
                jigsaws = part.rotated(piece.getRotation(), templates).shuffled(random);
            } else {
                jigsaws = Part.parse(part.element.getShuffledJigsawBlocks(templates, origin, piece.getRotation(), random));
                origin = BlockPos.ZERO;
            }
            Space inside = null;
            BoundingBox box = piece.getBoundingBox();
            for (Jigsaw jigsaw : jigsaws) {
                BlockPos from = jigsaw.pos.offset(origin);
                BlockPos to = from.relative(jigsaw.front);
                ResourceKey<StructureTemplatePool> key = aliases.lookup(jigsaw.poolKey());
                Optional<? extends Holder<StructureTemplatePool>> pool = pools.getHolder(key);
                if (pool.isEmpty() || empty(pool.get())) {
                    DhTurbo.LOGGER.debug("Empty or non-existent pool: {}", key.location());
                    continue;
                }
                Holder<StructureTemplatePool> fallback = pool.get().value().getFallback();
                if (empty(fallback)) {
                    DhTurbo.LOGGER.debug("Empty or non-existent fallback pool of {}", key.location());
                    continue;
                }
                Space space = free;
                if (box.isInside(to)) {
                    if (inside == null) {
                        inside = new Space(box);
                    }
                    space = inside;
                }
                List<StructurePoolElement> candidates = new ArrayList<>();
                if (depth != maxDepth) {
                    candidates.addAll(pool.get().value().getShuffledTemplates(random));
                }
                candidates.addAll(fallback.value().getShuffledTemplates(random));
                fill(piece, jigsaw, from, to, space, depth, candidates);
            }
        }

        private static boolean empty(Holder<StructureTemplatePool> pool) {
            return pool.value().size() == 0 && !pool.is(Pools.EMPTY);
        }

        /** Places the first candidate that fits on the jigsaw. */
        private void fill(PoolElementStructurePiece piece, Jigsaw jigsaw, BlockPos from, BlockPos to, Space space, int depth,
                          List<StructurePoolElement> candidates) {
            StructureTemplatePool.Projection projection = piece.getElement().getProjection();
            boolean rigid = projection == StructureTemplatePool.Projection.RIGID;
            int floor = piece.getBoundingBox().minY();
            int jigsawHeight = from.getY() - floor;
            // Vanilla's mark for a height not looked up yet.
            int surface = -1;
            misfits.clear();
            for (StructurePoolElement element : candidates) {
                if (element == EmptyPoolElement.INSTANCE) {
                    break;
                }
                Part part = part(element);
                StructureTemplatePool.Projection childProjection = element.getProjection();
                boolean childRigid = childProjection == StructureTemplatePool.Projection.RIGID;
                for (Rotation rotation : Rotation.getShuffled(random)) {
                    int rotationBit = 1 << rotation.ordinal();
                    Rotated rotated;
                    Jigsaw[] childJigsaws;
                    if (part.remembered) {
                        rotated = part.rotated(rotation, templates);
                        if ((misfits.getInt(part) & rotationBit) != 0) {
                            rotated.skip(random);
                            continue;
                        }
                        childJigsaws = rotated.shuffled(random);
                    } else {
                        childJigsaws = Part.parse(element.getShuffledJigsawBlocks(templates, BlockPos.ZERO, rotation, random));
                        rotated = new Rotated(childJigsaws, element.getBoundingBox(templates, BlockPos.ZERO, rotation));
                    }
                    int expansion = -1;
                    for (Jigsaw childJigsaw : childJigsaws) {
                        if (!jigsaw.attaches(childJigsaw)) {
                            continue;
                        }
                        if (expansion < 0) {
                            expansion = part.remembered ? expansions.getInt(rotated) : -1;
                            if (expansion < 0) {
                                expansion = expansion(rotated);
                                if (part.remembered) {
                                    expansions.put(rotated, expansion);
                                }
                            }
                        }
                        BlockPos position = to.subtract(childJigsaw.pos);
                        BoundingBox childBox = part.remembered
                                ? rotated.box.moved(position.getX(), position.getY(), position.getZ())
                                : element.getBoundingBox(templates, position, rotation);
                        int childJigsawHeight = childJigsaw.pos.getY();
                        int step = jigsawHeight - childJigsawHeight + jigsaw.front.getStepY();
                        int childFloor;
                        if (rigid && childRigid) {
                            childFloor = floor + step;
                        } else {
                            if (surface == -1) {
                                surface = surface(from);
                            }
                            childFloor = surface - childJigsawHeight;
                        }
                        int lift = childFloor - childBox.minY();
                        childBox = childBox.moved(0, lift, 0);
                        position = position.offset(0, lift, 0);
                        if (expansion > 0) {
                            int up = Math.max(expansion + 1, childBox.maxY() - childBox.minY());
                            childBox.encapsulate(new BlockPos(childBox.minX(), childBox.minY() + up, childBox.minZ()));
                        }
                        if (!space.fits(childBox)) {
                            continue;
                        }
                        space.take(childBox);
                        int delta = piece.getGroundLevelDelta();
                        int childDelta = childRigid ? delta - step : element.getGroundLevelDelta();
                        PoolElementStructurePiece child = new PoolElementStructurePiece(templates, element, position,
                                childDelta, rotation, childBox, liquidSettings);
                        int junctionY;
                        if (rigid) {
                            junctionY = floor + jigsawHeight;
                        } else if (childRigid) {
                            junctionY = childFloor + childJigsawHeight;
                        } else {
                            if (surface == -1) {
                                surface = surface(from);
                            }
                            junctionY = surface + step / 2;
                        }
                        piece.addJunction(new JigsawJunction(to.getX(), junctionY - jigsawHeight + delta, to.getZ(), step,
                                childProjection));
                        child.addJunction(new JigsawJunction(from.getX(), junctionY - childJigsawHeight + childDelta,
                                from.getZ(), -step, projection));
                        pieces.add(child);
                        if (depth + 1 <= maxDepth) {
                            placing.add(new PieceState(child, space, depth + 1), jigsaw.placementPriority);
                        }
                        return;
                    }
                    if (part.remembered) {
                        misfits.put(part, misfits.getInt(part) | rotationBit);
                    }
                }
            }
        }

        private int surface(BlockPos pos) {
            return chunkGenerator.getFirstFreeHeight(pos.getX(), pos.getZ(), Heightmap.Types.WORLD_SURFACE_WG, level,
                    randomState);
        }

        /** The tallest piece the pools of the jigsaws facing into the element may put there; 0 without the hack. */
        private int expansion(Rotated rotated) {
            if (!expansionHack || rotated.box.getYSpan() > 16) {
                return 0;
            }
            int tallest = 0;
            for (Jigsaw jigsaw : rotated.jigsaws) {
                if (rotated.box.isInside(jigsaw.pos.relative(jigsaw.front))) {
                    Optional<? extends Holder<StructureTemplatePool>> pool = pools.getHolder(aliases.lookup(jigsaw.poolKey()));
                    if (pool.isPresent()) {
                        tallest = Math.max(tallest, Math.max(pool.get().value().getMaxSize(templates),
                                pool.get().value().getFallback().value().getMaxSize(templates)));
                    }
                }
            }
            return tallest;
        }
    }
}

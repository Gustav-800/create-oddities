package dev.createoddities.blueprint;

/**
 * Finite square view range of a Track Planning Blueprint.
 *
 * <p>Stations are first enclosed in an axis-aligned minimal square. If that
 * square is smaller than 3x3 chunks (48 blocks), the actual range is directly
 * 48 blocks (no doubling); otherwise the side length is doubled while the
 * center stays the same. The resulting square is then expanded outward to the
 * smallest chunk-aligned square that fully covers it, so every chunk touching
 * the range is contained in it as a whole and the map borders land exactly on
 * chunk borders.</p>
 */
public final class TrackPlanRange {
    public static final int MIN_SIDE_BLOCKS = 48;
    private final double centerX;
    private final double centerZ;
    private final double side;

    private TrackPlanRange(double centerX, double centerZ, double side) {
        this.centerX = centerX;
        this.centerZ = centerZ;
        this.side = side;
    }

    /** Each point is {blockX, blockZ}; the station point is the block center. */
    public static TrackPlanRange fromStationBlocks(Iterable<int[]> stationBlocks) {
        double minX = Double.POSITIVE_INFINITY;
        double minZ = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxZ = Double.NEGATIVE_INFINITY;
        boolean any = false;
        for (int[] p : stationBlocks) {
            double x = p[0] + 0.5;
            double z = p[1] + 0.5;
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minZ = Math.min(minZ, z);
            maxZ = Math.max(maxZ, z);
            any = true;
        }
        if (!any) {
            return null;
        }
        double span = Math.max(maxX - minX, maxZ - minZ);
        double rawSide = span < MIN_SIDE_BLOCKS ? MIN_SIDE_BLOCKS : span * 2.0;
        return alignToChunks((minX + maxX) * 0.5, (minZ + maxZ) * 0.5, rawSide);
    }

    public static final int CHUNK_SIZE = 16;

    /**
     * Expands a raw square to the smallest chunk-aligned square that fully
     * covers it. The square's sides land on multiples of 16, and its centre
     * stays as close to the raw centre as the coverage constraint allows.
     */
    private static TrackPlanRange alignToChunks(double rawCenterX, double rawCenterZ, double rawSide) {
        double rawMinX = rawCenterX - rawSide * 0.5;
        double rawMaxX = rawCenterX + rawSide * 0.5;
        double rawMinZ = rawCenterZ - rawSide * 0.5;
        double rawMaxZ = rawCenterZ + rawSide * 0.5;
        int chunkMinX = (int) Math.floor(rawMinX / CHUNK_SIZE);
        int chunkMaxX = (int) Math.ceil(rawMaxX / CHUNK_SIZE) - 1;
        int chunkMinZ = (int) Math.floor(rawMinZ / CHUNK_SIZE);
        int chunkMaxZ = (int) Math.ceil(rawMaxZ / CHUNK_SIZE) - 1;
        int chunks = Math.max(chunkMaxX - chunkMinX + 1, chunkMaxZ - chunkMinZ + 1);
        int leftChunk = clampChunk((int) Math.floor(rawCenterX / CHUNK_SIZE - chunks / 2.0),
                chunkMaxX - chunks + 1, chunkMinX);
        int topChunk = clampChunk((int) Math.floor(rawCenterZ / CHUNK_SIZE - chunks / 2.0),
                chunkMaxZ - chunks + 1, chunkMinZ);
        double alignedCenterX = (leftChunk + chunks / 2.0) * CHUNK_SIZE;
        double alignedCenterZ = (topChunk + chunks / 2.0) * CHUNK_SIZE;
        return new TrackPlanRange(alignedCenterX, alignedCenterZ, chunks * (double) CHUNK_SIZE);
    }

    private static int clampChunk(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    public double centerX() {
        return centerX;
    }

    public double centerZ() {
        return centerZ;
    }

    public double side() {
        return side;
    }

    public double minX() {
        return centerX - side * 0.5;
    }

    public double maxX() {
        return centerX + side * 0.5;
    }

    public double minZ() {
        return centerZ - side * 0.5;
    }

    public double maxZ() {
        return centerZ + side * 0.5;
    }

    public boolean contains(double worldX, double worldZ) {
        return worldX >= minX() && worldX <= maxX() && worldZ >= minZ() && worldZ <= maxZ();
    }

    public boolean containsChunk(int chunkX, int chunkZ) {
        return contains(chunkX * 16.0 + 8.0, chunkZ * 16.0 + 8.0);
    }

    /**
     * Whether the chunk's 16x16 block area overlaps the range with positive
     * area. The range square is rarely aligned to chunk borders, so a chunk
     * whose centre is outside the range can still be partially visible inside
     * it; such boundary chunks must be surveyed and drawn (the map view clips
     * the part outside the range).
     */
    public boolean intersectsChunk(int chunkX, int chunkZ) {
        double x0 = chunkX * 16.0;
        double z0 = chunkZ * 16.0;
        return maxX() > x0 && minX() < x0 + 16.0 && maxZ() > z0 && minZ() < z0 + 16.0;
    }
}

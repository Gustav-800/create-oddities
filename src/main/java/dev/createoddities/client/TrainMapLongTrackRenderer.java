package dev.createoddities.client;

import com.simibubi.create.CreateClient;
import com.simibubi.create.compat.trainmap.TrainMapRenderer;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import com.simibubi.create.content.trains.track.BezierConnection;
import net.createmod.catnip.data.Couple;
import net.createmod.catnip.data.Iterate;
import net.createmod.catnip.data.Pair;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Map;
import java.util.Map.Entry;

/**
 * Copy of Create's TrainMapManager.renderPhase with one change: non-45
 * straight edges are rasterised using their actual slope instead of always
 * stepping one pixel in both X and Z. This is needed for 2:1 Long Train Track
 * edges, which Create's train map otherwise draws as 45-degree diagonals.
 *
 * <p>Orthogonal, 45-degree and Bezier edges keep Create's original drawing
 * behaviour. The collision list is still passed back to Create's
 * highlightYDifferences pass.</p>
 */
public final class TrainMapLongTrackRenderer {
    private static final int PHASE_BACKGROUND = 0;
    private static final int PHASE_STRAIGHTS = 1;
    private static final int PHASE_CURVES = 2;

    private TrainMapLongTrackRenderer() {
    }

    public static void renderPhase(TrainMapRenderer map, List<Couple<Integer>> collisions, int mainColor,
                                   int darkerColor, int phase) {
        int outlineColor = 0xFF_000000;
        int portalFrameColor = 0xFF_4C2D5B;
        int portalColor = 0xFF_FF7FD6;

        for (TrackGraph graph : CreateClient.RAILWAYS.trackNetworks.values()) {
            for (TrackNodeLocation nodeLocation : graph.getNodes()) {
                if (nodeLocation.dimension != map.trackingDim) {
                    continue;
                }
                TrackNode node = graph.locateNode(nodeLocation);
                Map<TrackNode, TrackEdge> connectionsFrom = graph.getConnectionsFrom(node);

                int hashCode = node.hashCode();
                for (Entry<TrackNode, TrackEdge> entry : connectionsFrom.entrySet()) {
                    TrackNode other = entry.getKey();
                    TrackNodeLocation otherLocation = other.getLocation();
                    TrackEdge edge = entry.getValue();
                    BezierConnection turn = edge.getTurn();

                    // Portal track
                    if (edge.isInterDimensional()) {
                        Vec3 vec = node.getLocation().getLocation();
                        int x = Mth.floor(vec.x);
                        int z = Mth.floor(vec.z);
                        if (phase == PHASE_CURVES) {
                            continue;
                        }
                        if (phase == PHASE_BACKGROUND) {
                            map.setPixels(x - 3, z - 2, x + 3, z + 2, outlineColor);
                            map.setPixels(x - 2, z - 3, x + 2, z + 3, outlineColor);
                            continue;
                        }

                        int a = createoddities$mapYtoAlpha(Mth.floor(vec.y()));
                        for (int xi = x - 2; xi <= x + 2; xi++) {
                            for (int zi = z - 2; zi <= z + 2; zi++) {
                                int alphaAt = map.alphaAt(xi, zi);
                                if (alphaAt > 0 && alphaAt != a) {
                                    collisions.add(Couple.create(xi, zi));
                                }
                                int c = (xi - x) * (xi - x) + (zi - z) * (zi - z) > 2
                                        ? portalFrameColor : portalColor;
                                if (alphaAt <= a) {
                                    map.setPixel(xi, zi, createoddities$markY(c, vec.y()));
                                }
                            }
                        }
                        continue;
                    }

                    if (other.hashCode() > hashCode) {
                        continue;
                    }

                    if (turn == null) {
                        if (phase == PHASE_CURVES) {
                            continue;
                        }

                        float x1 = nodeLocation.getX();
                        float z1 = nodeLocation.getZ();
                        float x2 = otherLocation.getX();
                        float z2 = otherLocation.getZ();

                        double y1 = nodeLocation.getLocation().y();
                        double y2 = otherLocation.getLocation().y();

                        float xDiffSign = Math.signum(x2 - x1);
                        float zDiffSign = Math.signum(z2 - z1);
                        boolean diagonal = xDiffSign != 0 && zDiffSign != 0;
                        boolean fortyFive = diagonal
                                && Math.abs(Math.abs(x2 - x1) - Math.abs(z2 - z1)) < 1.0E-4f;

                        if (diagonal && !fortyFive) {
                            // Preserve the actual 2:1 (or other) slope when shortening
                            // the two endpoints away from the node centre.
                            float dx = x2 - x1;
                            float dz = z2 - z1;
                            double length = Math.sqrt(dx * dx + dz * dz);
                            double ux = dx / length;
                            double uz = dz / length;
                            double shrink = 0.25;
                            x1 += (float) (ux * shrink);
                            z1 += (float) (uz * shrink);
                            x2 -= (float) (ux * shrink);
                            z2 -= (float) (uz * shrink);
                        } else {
                            if (xDiffSign != 0) {
                                x2 -= xDiffSign * .25f;
                                x1 += xDiffSign * .25f;
                            }
                            if (zDiffSign != 0) {
                                z2 -= zDiffSign * .25f;
                                z1 += zDiffSign * .25f;
                            }
                        }

                        x1 /= 2;
                        x2 /= 2;
                        z1 /= 2;
                        z2 /= 2;

                        int y = Mth.floor(y1);
                        int a = createoddities$mapYtoAlpha(y);

                        if (diagonal) {
                            if (!fortyFive) {
                                createoddities$renderSlopedStraight(map, collisions, mainColor, darkerColor,
                                        outlineColor, phase, x1, z1, x2, z2, y1, y2);
                                continue;
                            }

                            int z = Mth.floor(z1);
                            int x = Mth.floor(x1);
                            for (int s = 0; s <= Math.abs(x1 - x2); s++) {
                                if (phase == PHASE_BACKGROUND) {
                                    map.setPixels(x - 1, z, x + 1, z + 1, outlineColor);
                                    map.setPixels(x, z - 1, x, z + 2, outlineColor);
                                    x += xDiffSign;
                                    z += zDiffSign;
                                    continue;
                                }

                                int alphaAt = map.alphaAt(x, z);
                                if (alphaAt > 0 && alphaAt != a) {
                                    collisions.add(Couple.create(x, z));
                                }
                                if (alphaAt <= a) {
                                    map.setPixel(x, z, createoddities$markY(mainColor, y));
                                }
                                if (map.alphaAt(x, z + 1) < a) {
                                    map.setPixel(x, z + 1, createoddities$markY(darkerColor, y));
                                }
                                x += xDiffSign;
                                z += zDiffSign;
                            }
                            continue;
                        }

                        // Straight (orthogonal)
                        if (phase == PHASE_BACKGROUND) {
                            int x1i = Mth.floor(Math.min(x1, x2));
                            int z1i = Mth.floor(Math.min(z1, z2));
                            int x2i = Mth.floor(Math.max(x1, x2));
                            int z2i = Mth.floor(Math.max(z1, z2));

                            map.setPixels(x1i - 1, z1i, x2i + 1, z2i, outlineColor);
                            map.setPixels(x1i, z1i - 1, x2i, z2i + 1, outlineColor);
                            continue;
                        }

                        int z = Mth.floor(z1);
                        int x = Mth.floor(x1);
                        float diff = Math.max(Math.abs(x1 - x2), Math.abs(z1 - z2));
                        double yStep = (y2 - y1) / diff;

                        for (int s = 0; s <= diff; s++) {
                            int alphaAt = map.alphaAt(x, z);
                            if (alphaAt > 0 && alphaAt != a) {
                                collisions.add(Couple.create(x, z));
                            }
                            if (alphaAt <= a) {
                                map.setPixel(x, z, createoddities$markY(mainColor, y));
                            }
                            x += xDiffSign;
                            y += yStep;
                            z += zDiffSign;
                        }
                        continue;
                    }

                    if (phase == PHASE_STRAIGHTS) {
                        continue;
                    }

                    BlockPos origin = turn.bePositions.getFirst();
                    Map<Pair<Integer, Integer>, Double> rasterise = turn.rasterise();

                    for (boolean antialias : Iterate.falseAndTrue) {
                        for (Entry<Pair<Integer, Integer>, Double> offset : rasterise.entrySet()) {
                            Pair<Integer, Integer> xz = offset.getKey();
                            int x = origin.getX() + xz.getFirst();
                            int y = Mth.floor(origin.getY() + offset.getValue() + 0.5);
                            int z = origin.getZ() + xz.getSecond();

                            if (phase == PHASE_BACKGROUND) {
                                map.setPixels(x - 1, z, x + 1, z, outlineColor);
                                map.setPixels(x, z - 1, x, z + 1, outlineColor);
                                continue;
                            }

                            int a = createoddities$mapYtoAlpha(y);
                            if (!antialias) {
                                int alphaAt = map.alphaAt(x, z);
                                if (alphaAt > 0 && alphaAt != a) {
                                    collisions.add(Couple.create(x, z));
                                }
                                if (alphaAt > a) {
                                    continue;
                                }
                                map.setPixel(x, z, createoddities$markY(mainColor, y));
                                continue;
                            }

                            boolean mainColorBelowLeft = map.is(x + 1, z + 1, mainColor)
                                    && Math.abs(map.alphaAt(x + 1, z + 1) - a) <= 1;
                            boolean mainColorBelowRight = map.is(x - 1, z + 1, mainColor)
                                    && Math.abs(map.alphaAt(x - 1, z + 1) - a) <= 1;

                            if (mainColorBelowLeft || mainColorBelowRight) {
                                int alphaAt = map.alphaAt(x, z + 1);
                                if (alphaAt > 0 && alphaAt != a) {
                                    collisions.add(Couple.create(x, z));
                                }
                                if (alphaAt >= a) {
                                    continue;
                                }
                                map.setPixel(x, z + 1, createoddities$markY(darkerColor, y));

                                if (map.isEmpty(x + 1, z + 1)) {
                                    map.setPixel(x + 1, z + 1, outlineColor);
                                }
                                if (map.isEmpty(x - 1, z + 1)) {
                                    map.setPixel(x - 1, z + 1, outlineColor);
                                }
                                if (map.isEmpty(x, z + 2)) {
                                    map.setPixel(x, z + 2, outlineColor);
                                }
                            }
                        }
                        if (phase == PHASE_BACKGROUND) {
                            break;
                        }
                    }
                }
            }
        }
    }

    private static void createoddities$renderSlopedStraight(TrainMapRenderer map,
                                                             List<Couple<Integer>> collisions,
                                                             int mainColor, int darkerColor, int outlineColor,
                                                             int phase, float x1, float z1, float x2, float z2,
                                                             double y1, double y2) {
        float dx = x2 - x1;
        float dz = z2 - z1;
        int steps = Math.max(1, (int) Math.ceil(Math.max(Math.abs(dx), Math.abs(dz))));

        for (int s = 0; s <= steps; s++) {
            float t = s / (float) steps;
            int x = Mth.floor(x1 + dx * t);
            int z = Mth.floor(z1 + dz * t);
            double y = y1 + (y2 - y1) * t;

            if (phase == PHASE_BACKGROUND) {
                map.setPixels(x - 1, z, x + 1, z + 1, outlineColor);
                map.setPixels(x, z - 1, x, z + 2, outlineColor);
                continue;
            }

            int a = createoddities$mapYtoAlpha(y);
            int alphaAt = map.alphaAt(x, z);
            if (alphaAt > 0 && alphaAt != a) {
                collisions.add(Couple.create(x, z));
            }
            if (alphaAt <= a) {
                map.setPixel(x, z, createoddities$markY(mainColor, y));
            }
            if (map.alphaAt(x, z + 1) < a) {
                map.setPixel(x, z + 1, createoddities$markY(darkerColor, y));
            }
        }
    }

    private static int createoddities$mapYtoAlpha(double y) {
        int minY = Minecraft.getInstance().level.getMinBuildHeight();
        return Mth.clamp(32 + Mth.floor((y - minY) / 4.0), 0, 255);
    }

    private static int createoddities$markY(int color, double y) {
        return FastColor.ABGR32.color(createoddities$mapYtoAlpha(y), color);
    }
}

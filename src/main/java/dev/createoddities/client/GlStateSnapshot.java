package dev.createoddities.client;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

import java.nio.ByteBuffer;
import java.nio.DoubleBuffer;
import java.nio.IntBuffer;

/**
 * Captures the raw OpenGL state touched by a custom track draw so a callback
 * running inside Distant Horizons can hand control back without changing the
 * state DH's own post-processing and apply pass expect.
 */
public final class GlStateSnapshot {
    private static final int TEXTURE_UNITS = 8;
    private static final DoubleBuffer DEPTH_RANGE_BUFFER = org.lwjgl.BufferUtils.createDoubleBuffer(2);
    private static final ByteBuffer COLOR_MASK_BUFFER = ByteBuffer.allocateDirect(4);

    private final int drawFramebuffer;
    private final int readFramebuffer;
    private final int program;
    private final int vertexArray;
    private final int arrayBuffer;
    private final int elementArrayBuffer;
    private final int activeTexture;
    private final int[] textureBindings = new int[TEXTURE_UNITS];

    private final boolean blend;
    private final int blendSrcRgb;
    private final int blendDstRgb;
    private final int blendSrcAlpha;
    private final int blendDstAlpha;
    private final int blendEquationRgb;
    private final int blendEquationAlpha;

    private final boolean depthTest;
    private final int depthFunc;
    private final boolean depthMask;
    private final boolean cullFace;
    private final int cullFaceMode;
    private final int frontFace;
    private final boolean colorLogic;
    private final int colorLogicMode;
    private final boolean scissorTest;
    private final int[] scissorBox = new int[4];
    private final int[] viewport = new int[4];
    private final int polygonMode;
    private final boolean framebufferSrgb;
    private final boolean[] colorMask = new boolean[4];
    private final double depthRangeNear;
    private final double depthRangeFar;

    private GlStateSnapshot() {
        drawFramebuffer = GL30.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        readFramebuffer = GL30.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        program = GL20.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        vertexArray = GL30.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
        arrayBuffer = GL15.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
        elementArrayBuffer = GL15.glGetInteger(GL15.GL_ELEMENT_ARRAY_BUFFER_BINDING);
        activeTexture = GL13.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        for (int i = 0; i < TEXTURE_UNITS; i++) {
            GL13.glActiveTexture(GL13.GL_TEXTURE0 + i);
            textureBindings[i] = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        }
        GL13.glActiveTexture(activeTexture);

        blend = GL11.glIsEnabled(GL11.GL_BLEND);
        blendSrcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        blendDstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        blendSrcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
        blendDstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        blendEquationRgb = GL11.glGetInteger(GL20.GL_BLEND_EQUATION_RGB);
        blendEquationAlpha = GL11.glGetInteger(GL20.GL_BLEND_EQUATION_ALPHA);

        depthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        depthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
        depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        cullFace = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        cullFaceMode = GL11.glGetInteger(GL11.GL_CULL_FACE_MODE);
        frontFace = GL11.glGetInteger(GL11.GL_FRONT_FACE);
        colorLogic = GL11.glIsEnabled(GL11.GL_COLOR_LOGIC_OP);
        colorLogicMode = GL11.glGetInteger(GL11.GL_LOGIC_OP_MODE);
        scissorTest = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        readInts(GL11.GL_SCISSOR_BOX, scissorBox);
        readInts(GL11.GL_VIEWPORT, viewport);
        polygonMode = GL11.glGetInteger(GL11.GL_POLYGON_MODE);
        framebufferSrgb = GL30.glIsEnabled(GL30.GL_FRAMEBUFFER_SRGB);
        DoubleBuffer range = DEPTH_RANGE_BUFFER;
        range.clear();
        GL11.glGetDoublev(GL11.GL_DEPTH_RANGE, range);
        depthRangeNear = range.get(0);
        depthRangeFar = range.get(1);
        ByteBuffer mask = COLOR_MASK_BUFFER;
        mask.clear();
        GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, mask);
        for (int i = 0; i < 4; i++) {
            colorMask[i] = mask.get(i) != 0;
        }
    }

    public static GlStateSnapshot capture() {
        return new GlStateSnapshot();
    }

    public void restore() {
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFramebuffer);
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFramebuffer);
        GL20.glUseProgram(program);
        GL30.glBindVertexArray(vertexArray);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, arrayBuffer);
        GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, elementArrayBuffer);
        for (int i = 0; i < TEXTURE_UNITS; i++) {
            GL13.glActiveTexture(GL13.GL_TEXTURE0 + i);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, textureBindings[i]);
        }
        GL13.glActiveTexture(activeTexture);

        setEnabled(GL11.GL_BLEND, blend);
        GL14.glBlendFuncSeparate(blendSrcRgb, blendDstRgb, blendSrcAlpha, blendDstAlpha);
        GL20.glBlendEquationSeparate(blendEquationRgb, blendEquationAlpha);

        setEnabled(GL11.GL_DEPTH_TEST, depthTest);
        GL11.glDepthFunc(depthFunc);
        GL11.glDepthMask(depthMask);
        setEnabled(GL11.GL_CULL_FACE, cullFace);
        GL11.glCullFace(cullFaceMode);
        GL11.glFrontFace(frontFace);
        setEnabled(GL11.GL_COLOR_LOGIC_OP, colorLogic);
        GL11.glLogicOp(colorLogicMode);
        setEnabled(GL11.GL_SCISSOR_TEST, scissorTest);
        GL11.glScissor(scissorBox[0], scissorBox[1], scissorBox[2], scissorBox[3]);
        GL11.glViewport(viewport[0], viewport[1], viewport[2], viewport[3]);
        GL11.glPolygonMode(GL11.GL_FRONT_AND_BACK, polygonMode);
        setEnabled(GL30.GL_FRAMEBUFFER_SRGB, framebufferSrgb);
        GL11.glDepthRange(depthRangeNear, depthRangeFar);
        GL11.glColorMask(colorMask[0], colorMask[1], colorMask[2], colorMask[3]);
    }

    private static void setEnabled(int capability, boolean enabled) {
        if (enabled) {
            GL11.glEnable(capability);
        } else {
            GL11.glDisable(capability);
        }
    }

    private static void readInts(int name, int[] target) {
        IntBuffer buffer = org.lwjgl.BufferUtils.createIntBuffer(target.length);
        GL11.glGetIntegerv(name, buffer);
        for (int i = 0; i < target.length; i++) {
            target[i] = buffer.get(i);
        }
    }
}

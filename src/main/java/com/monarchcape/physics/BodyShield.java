package com.monarchcape.physics;

import org.joml.Matrix4f;

/**
 * The player's actual animated pose (swinging limbs, crouching, hero poses) as a set of boxes for {@link CapeCloth} to stay
 * out of.
 */
public final class BodyShield {
    static final int MAX_PARTS = 12;
    /** In the order in which they are added: head, torso, arms, legs, space between the legs. */
    static final int HEAD = 0;
    static final int TORSO = 1;
    private static final int FIRST_LEG = 4;

    private final Matrix4f originToModel = new Matrix4f();
    private final Matrix4f[] modelToPart = new Matrix4f[MAX_PARTS];
    private final float[][] halfSize = new float[MAX_PARTS][3];
    private int parts = 0;
    private boolean active = false;

    public BodyShield() {
        for (int i = 0; i < MAX_PARTS; i++) {
            modelToPart[i] = new Matrix4f();
        }
    }

    /** Starts a new pose. The matrix converts from the entity-relative space the cloth lives in to model space. */
    public void begin(Matrix4f originToModel) {
        this.originToModel.set(originToModel);
        parts = 0;
        active = true;
    }

    /** Adds one posed body part. The box is in model pixels (1/16) local to the part, as in the vanilla player mesh. */
    public void addBox(Matrix4f partToModel, float x0, float y0, float z0, float x1, float y1, float z1, float inflate) {
        if (parts == MAX_PARTS) {
            return;
        }
        modelToPart[parts].set(partToModel).translate((x0 + x1) / 32f, (y0 + y1) / 32f, (z0 + z1) / 32f).invert();
        float[] half = halfSize[parts++];
        half[0] = (x1 - x0) / 32f + inflate / 16f;
        half[1] = (y1 - y0) / 32f + inflate / 16f;
        half[2] = (z1 - z0) / 32f + inflate / 16f;
    }

    int parts() {
        return active ? parts : 0;
    }

    /** Matrix from positions relative to the player to those of a part, whose box is centred on 0. */
    void toPart(int part, Matrix4f out) {
        modelToPart[part].mul(originToModel, out);
    }

    float[] halfSize(int part) {
        return halfSize[part];
    }

    /** Both legs and the space between them. */
    boolean isLeg(int part) {
        return part >= FIRST_LEG && part < FIRST_LEG + 3;
    }
}

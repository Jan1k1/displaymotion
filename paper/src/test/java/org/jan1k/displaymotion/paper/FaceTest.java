package org.jan1k.displaymotion.paper;

import org.jan1k.displaymotion.Affine;
import org.jan1k.displaymotion.Pose;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FaceTest {

    private static final float[][] OUT = {{0, 0, 1}, {0, 0, -1}, {1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}};

    @Test
    void everySideOfABoxLooksOutward() {
        Pose[] sides = ModelBuilder.boxSides(2f, 1f, 0.5f);
        float[] matrix = new float[Affine.SIZE];
        for (int i = 0; i < sides.length; i++) {
            Pose side = sides[i];
            Affine.fromPose(side.x(), side.y(), side.z(), side.pitch(), side.yaw(), side.roll(), 1f, 1f, 1f, matrix, 0);
            for (int axis = 0; axis < 3; axis++) {
                assertEquals(OUT[i][axis], matrix[6 + axis], 1e-5f, "side " + i);
            }
        }
    }

    @Test
    void sidesAreAsBigAsTheBox() {
        Pose[] sides = ModelBuilder.boxSides(2f, 1f, 0.5f);
        assertEquals(2f, sides[0].scaleX(), 0.01f);
        assertEquals(1f, sides[0].scaleY(), 0.01f);
        assertEquals(0.5f, sides[2].scaleX(), 0.01f);
        assertEquals(0.5f, sides[4].scaleY(), 0.01f);
    }
}

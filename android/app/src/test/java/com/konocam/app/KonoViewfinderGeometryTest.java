package com.konocam.app;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public class KonoViewfinderGeometryTest {
    @Test public void jellyStarRatiosStayInsideCenteredFourByThreeFrame() {
        double[] aspects = {.75, 9.0/16, 1.0/2.39, 1, 1.0/1.19};
        int[][] sizes = {{640,480}, {640,360}, {640,268}, {480,480}, {571,480}};
        for (int i = 0; i < aspects.length; i++) {
            var landscape = KonoCameraController.centeredStillPreview(854,480,66,aspects[i]);
            var portrait = KonoCameraController.centeredStillPreview(480,854,66,aspects[i]);
            assertEquals(sizes[i][0],landscape.width);
            assertEquals(sizes[i][1],landscape.height);
            assertEquals((854-sizes[i][0])/2,landscape.x);
            assertEquals((480-sizes[i][1])/2,landscape.y);
            assertEquals(landscape.height,portrait.width);
            assertEquals(landscape.width,portrait.height);
        }
    }
}

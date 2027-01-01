package com.pushwoosh.richmedia;

import android.view.View;
import android.view.animation.AlphaAnimation;
import android.view.animation.Animation;
import android.view.animation.TranslateAnimation;

import com.pushwoosh.richmedia.animation.RichMediaAnimation;
import com.pushwoosh.richmedia.animation.RichMediaAnimationCrossFade;
import com.pushwoosh.richmedia.animation.RichMediaAnimationSlideBottom;
import com.pushwoosh.richmedia.animation.RichMediaAnimationSlideLeft;
import com.pushwoosh.richmedia.animation.RichMediaAnimationSlideRight;
import com.pushwoosh.richmedia.animation.RichMediaAnimationSlideTop;
import com.pushwoosh.testutil.WhiteboxHelper;

import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mockito;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = "AndroidManifest.xml")
public class RichMediaAnimationTest {

    private static final int PARENT_HEIGHT = 100;
    private static final int PARENT_WIDTH = 160;

    private final List<Animation> animations = new ArrayList<>();
    private View view;
    private View parent;
    private Animation.AnimationListener listener;

    @Before
    public void setUp() {
        view = new View(RuntimeEnvironment.getApplication()) {
            @Override
            public void startAnimation(Animation animation) {
                animations.add(animation);
            }
        };
        parent = new View(RuntimeEnvironment.getApplication());
        parent.layout(0, 0, PARENT_WIDTH, PARENT_HEIGHT);
        listener = Mockito.mock(Animation.AnimationListener.class);
    }

    private Animation startedAnimation() {
        Assert.assertEquals(1, animations.size());
        return animations.get(0);
    }

    @Test
    public void openAnimationTopSlideShouldStartTranslateAnimation() {
        RichMediaAnimation richMediaAnimation = new RichMediaAnimationSlideTop();
        richMediaAnimation.openAnimation(view, parent);
        assertTranslateAnimation(0, 0, -PARENT_HEIGHT, 0);
    }

    private void assertTranslateAnimation(float fromXDelta, float toXDelta, float fromYDelta, float toYDelta) {
        Animation animation = startedAnimation();
        Assert.assertTrue(animation instanceof TranslateAnimation);

        float mFromXValue = (float) WhiteboxHelper.getInternalState(animation, "mFromXValue");
        Assert.assertEquals(fromXDelta, mFromXValue, 0);
        float mFromYValue = (float) WhiteboxHelper.getInternalState(animation, "mFromYValue");
        Assert.assertEquals(fromYDelta, mFromYValue, 0);
        float mToYValue = (float) WhiteboxHelper.getInternalState(animation, "mToYValue");
        Assert.assertEquals(toYDelta, mToYValue, 0);
        float mToXValue = (float) WhiteboxHelper.getInternalState(animation, "mToXValue");
        Assert.assertEquals(toXDelta, mToXValue, 0);
    }

    @Test
    public void openAnimationBottomSlideShouldStartTranslateAnimation() {
        RichMediaAnimation richMediaAnimation = new RichMediaAnimationSlideBottom();
        richMediaAnimation.openAnimation(view, parent);
        assertTranslateAnimation(0, 0, PARENT_HEIGHT, 0);
    }

    @Test
    public void openAnimationLeftSlideShouldStartTranslateAnimation() {
        RichMediaAnimation richMediaAnimation = new RichMediaAnimationSlideLeft();
        richMediaAnimation.openAnimation(view, parent);
        assertTranslateAnimation(-PARENT_WIDTH, 0, 0, 0);
    }

    @Test
    public void openAnimationRightSlideShouldStartTranslateAnimation() {
        RichMediaAnimation richMediaAnimation = new RichMediaAnimationSlideRight();
        richMediaAnimation.openAnimation(view, parent);
        assertTranslateAnimation(PARENT_WIDTH, 0, 0, 0);
    }

    @Test
    public void openAnimationCrossFadeShouldStartTranslateAnimation() {
        RichMediaAnimation richMediaAnimation = new RichMediaAnimationCrossFade();

        richMediaAnimation.openAnimation(view, parent);

        Assert.assertTrue(startedAnimation() instanceof AlphaAnimation);
    }

    @Test
    public void closeAnimationCrossFadeShouldStartTranslateAnimation() {
        RichMediaAnimation richMediaAnimation = new RichMediaAnimationCrossFade();

        richMediaAnimation.closeAnimation(view, parent, listener);

        Assert.assertTrue(startedAnimation() instanceof AlphaAnimation);
    }

    @Test
    public void closeAnimationTopSlideShouldStartTranslateAnimation() {
        RichMediaAnimation richMediaAnimation = new RichMediaAnimationSlideTop();
        richMediaAnimation.closeAnimation(view, parent, listener);
        assertTranslateAnimation(0, 0, 0, -PARENT_HEIGHT);
    }

    @Test
    public void closeAnimationBottomSlideShouldStartTranslateAnimation() {
        RichMediaAnimation richMediaAnimation = new RichMediaAnimationSlideBottom();
        richMediaAnimation.closeAnimation(view, parent, listener);
        assertTranslateAnimation(0, 0, 0, PARENT_HEIGHT);
    }

    @Test
    public void closeAnimationRightSlideShouldStartTranslateAnimation() {
        RichMediaAnimation richMediaAnimation = new RichMediaAnimationSlideRight();
        richMediaAnimation.closeAnimation(view, parent, listener);
        assertTranslateAnimation(0, PARENT_WIDTH, 0, 0);
    }

    @Test
    public void closeAnimationLeftSlideShouldStartTranslateAnimation() {
        RichMediaAnimation richMediaAnimation = new RichMediaAnimationSlideLeft();
        richMediaAnimation.closeAnimation(view, parent, listener);
        assertTranslateAnimation(0, -PARENT_WIDTH, 0, 0);
    }
}

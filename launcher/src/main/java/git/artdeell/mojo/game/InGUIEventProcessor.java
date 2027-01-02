package git.artdeell.mojo.game;

import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import git.artdeell.mojo.Tools;
import git.artdeell.mojo.input.mouse.Scroller;
import git.artdeell.mojo.prefs.LauncherPreferences;

import git.artdeell.mojo.CallbackBridge;

/**
 * GUI cursor, behaving like Zalith Launcher 2:
 * virtual mouse shown: slide moves the cursor, tap clicks at the cursor,
 * hold then slide drags. Virtual mouse hidden: the cursor follows the finger.
 */
public class InGUIEventProcessor extends TouchEventProcessor {
    public static final float FINGER_SCROLL_THRESHOLD = Tools.dpToPx(6);
    private static final int LONG_PRESS_MS = 300;

    private final View mView;
    private final int mTouchSlop;
    private View mTouchpad;
    private boolean mIsMouseDown = false;
    private boolean mDragging = false;
    private boolean mMultiTouch = false;
    private float mStartX, mStartY;
    private final Scroller mScroller = new Scroller(FINGER_SCROLL_THRESHOLD);
    private final Runnable mLongPress = () -> {
        if(!mDragging && !mMultiTouch) enableMouse();
    };

    public InGUIEventProcessor(GameView hostView) {
        super(hostView);
        mView = hostView;
        mTouchSlop = ViewConfiguration.get(hostView.getContext()).getScaledTouchSlop();
    }

    @Override
    public boolean processTouchEvent(MotionEvent motionEvent) {
        switch (motionEvent.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mTracker.startTracking(motionEvent);
                mDragging = false;
                mMultiTouch = false;
                mStartX = motionEvent.getX();
                mStartY = motionEvent.getY();
                if(!touchpadDisplayed()) {
                    sendTouchCoordinates(mStartX, mStartY);
                } else if(!LauncherPreferences.PREF_DISABLE_GESTURES) {
                    mView.postDelayed(mLongPress, LONG_PRESS_MS);
                }
                break;

            case MotionEvent.ACTION_POINTER_DOWN:
                if(!LauncherPreferences.PREF_DISABLE_GESTURES) {
                    mMultiTouch = true;
                    mView.removeCallbacks(mLongPress);
                }
                break;

            case MotionEvent.ACTION_MOVE:
                int pointerIndex = mTracker.trackEvent(motionEvent);
                if(motionEvent.getPointerCount() > 1 && !LauncherPreferences.PREF_DISABLE_GESTURES) {
                    mScroller.performScroll(mTracker.getMotionVector());
                    break;
                }
                float x = motionEvent.getX(pointerIndex);
                float y = motionEvent.getY(pointerIndex);
                if(!mDragging && Math.hypot(x - mStartX, y - mStartY) > mTouchSlop) {
                    mDragging = true;
                    mView.removeCallbacks(mLongPress);
                    if(!touchpadDisplayed() && !mMultiTouch) {
                        // Press where the drag began, so small items and sliders are grabbed
                        sendTouchCoordinates(mStartX, mStartY);
                        enableMouse();
                    }
                }
                if(touchpadDisplayed()) {
                    // A finger that is still within the slop must not nudge the cursor
                    if(mDragging || mIsMouseDown) applyMoveVector(mTracker.getMotionVector());
                } else if(mDragging) {
                    sendTouchCoordinates(x, y);
                }
                break;

            case MotionEvent.ACTION_UP:
                if(!mDragging && !mIsMouseDown && !mMultiTouch) {
                    CallbackBridge.performClick(MotionEvent.BUTTON_PRIMARY);
                }
                // fall through
            case MotionEvent.ACTION_CANCEL:
                release();
                break;
        }
        return true;
    }

    private boolean touchpadDisplayed() {
        return mTouchpad != null && mTouchpad.getVisibility() == View.VISIBLE;
    }

    public void setAbstractTouchpad(View touchpad) {
        mTouchpad = touchpad;
    }

    private void enableMouse() {
        if(mIsMouseDown) return;
        CallbackBridge.sendMouseButton(MotionEvent.BUTTON_PRIMARY, true);
        mIsMouseDown = true;
    }

    private void release() {
        mView.removeCallbacks(mLongPress);
        mScroller.resetScrollOvershoot();
        mTracker.cancelTracking();
        if(mIsMouseDown) {
            CallbackBridge.sendMouseButton(MotionEvent.BUTTON_PRIMARY, false);
            mIsMouseDown = false;
        }
    }

    @Override
    public void prepareForSwitching() {
        super.prepareForSwitching();
        release();
    }
}

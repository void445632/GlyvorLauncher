package com.kdt.mcgui;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.transition.Slide;
import android.transition.Transition;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.widget.ListView;
import android.widget.PopupWindow;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.core.content.res.ResourcesCompat;
import androidx.fragment.app.FragmentActivity;

import git.artdeell.mojo.R;

import git.artdeell.mojo.GlyvorApplication;
import git.artdeell.mojo.Tools;
import git.artdeell.mojo.extra.ExtraConstants;
import git.artdeell.mojo.extra.ExtraCore;
import git.artdeell.mojo.extra.ExtraListener;
import git.artdeell.mojo.fragments.InstanceEditorFragment;
import git.artdeell.mojo.fragments.ProfileTypeSelectFragment;
import git.artdeell.mojo.instances.DisplayInstance;
import git.artdeell.mojo.instances.Instances;
import git.artdeell.mojo.instances.InstanceAdapter;
import git.artdeell.mojo.instances.InstanceAdapterExtra;

import java.io.IOException;

import fr.spse.extended_view.ExtendedTextView;

/**
 * A class implementing custom spinner like behavior, notably:
 * dropdown popup view with a custom direction.
 */
public class mcVersionSpinner extends ExtendedTextView {
    private static final int VERSION_SPINNER_PROFILE_CREATE = 0;
    public mcVersionSpinner(@NonNull Context context) {
        super(context);
        init();
    }
    public mcVersionSpinner(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }
    public mcVersionSpinner(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    /* The class is in charge of displaying its own list with adapter content being known in advance */
    private ListView mListView = null;
    private PopupWindow mPopupWindow = null;
    private Transition mPopupEnterTransition;
    private Transition mPopupExitTransition;
    private ValueAnimator mBottomPanelAnimator;
    private View mBottomPanelBackground;
    private int mBottomPanelCollapsedHeight;
    private boolean mBottomPanelExpanded;
    private boolean mPanelCollapseRequested;
    private boolean mAnimatePanelDismiss = true;
    private int mSelectedIndex;

    private final InstanceAdapter mProfileAdapter = new InstanceAdapter(new InstanceAdapterExtra[]{
            new InstanceAdapterExtra(VERSION_SPINNER_PROFILE_CREATE,
                    R.string.create_instance,
                    ResourcesCompat.getDrawable(getResources(), R.drawable.ic_add, null)),
    });


    /** Set the selection AND saves it as a shared preference */
    public void setProfileSelection(int position){
        setSelection(position);
        Instances.setSelectedInstance((DisplayInstance) mProfileAdapter.getItem(position));
    }

    public void setSelection(int position){
        if(mListView != null) mListView.setSelection(position);
        mProfileAdapter.setView(this, position, false);
        mSelectedIndex = position;
        mProfileAdapter.applySelectionIndex(mSelectedIndex);
    }

    public void openProfileEditor(FragmentActivity fragmentActivity) {
        Object currentSelection = mProfileAdapter.getItem(mSelectedIndex);
        if(currentSelection instanceof InstanceAdapterExtra) {
            performExtraAction((InstanceAdapterExtra) currentSelection);
        }else{
            Tools.swapFragment(fragmentActivity, InstanceEditorFragment.class, InstanceEditorFragment.TAG, null);
        }
    }

    private void applyInstances(Instances instances) {
        mProfileAdapter.applyInstances(instances);
        setSelection(instances.selectedIndex);
    }

    /** Reload profiles from the file, forcing the spinner to consider the new data */
    public void reloadProfiles() {
        GlyvorApplication.sExecutorService.execute(()->{
            try {
                final Instances instances = Instances.loadDisplay();
                Tools.runOnUiThread(()->applyInstances(instances));
            } catch (final IOException e) {
                Tools.runOnUiThread(()->Tools.showError(getContext(), e));
            }
        });
    }

    /** Initialize various behaviors */
    private void init(){
        // Setup various attributes
        setTextSize(TypedValue.COMPLEX_UNIT_PX, getResources().getDimensionPixelSize(R.dimen._12ssp));
        setGravity(Gravity.CENTER_VERTICAL);
        int startPadding = getContext().getResources().getDimensionPixelOffset(R.dimen._17sdp);
        int endPadding = getContext().getResources().getDimensionPixelOffset(R.dimen._5sdp);
        setPaddingRelative(startPadding, 0, endPadding, 0);
        setCompoundDrawablePadding(startPadding);
        addOnAttachStateChangeListener(new ExtraAttachListener());
        setSelection(0);

        // Popup window behavior
        setOnClickListener(new OnClickListener() {
            final int offset = -getContext().getResources().getDimensionPixelOffset(R.dimen._4sdp);
            @Override
            public void onClick(View v) {
                if(mPopupWindow == null) getPopupWindow();

                if(mPopupWindow.isShowing()){
                    hidePopup(true);
                    return;
                }
                mPanelCollapseRequested = false;
                mPopupWindow.showAsDropDown(mcVersionSpinner.this, 0, offset);
                animateBottomPanel(true, true);
                // Post() is required for the layout inflation phase
                post(() -> mListView.setSelection(mSelectedIndex));
            }
        });
    }

    private void performExtraAction(InstanceAdapterExtra extra) {
        //Replace with switch-case if you want to add more extra actions
        if (extra.id == VERSION_SPINNER_PROFILE_CREATE) {
            Tools.swapFragment((FragmentActivity) getContext(), ProfileTypeSelectFragment.class,
                    ProfileTypeSelectFragment.TAG, null);
        }
    }


    /** Create the listView and popup window for the interface, and set up the click behavior */
    @SuppressLint("ClickableViewAccessibility")
    private void getPopupWindow(){
        mListView = (ListView) inflate(getContext(), R.layout.spinner_mc_version, null);
        mListView.setAdapter(mProfileAdapter);
        mListView.setOnItemClickListener((parent, view, position, id) -> {
            Object item = mProfileAdapter.getItem(position);
            if(item instanceof DisplayInstance) {
                hidePopup(true);
                setProfileSelection(position);
            }else if(item instanceof InstanceAdapterExtra) {
                hidePopup(false);
                performExtraAction((InstanceAdapterExtra) item);
            }
        });

        mPopupWindow = new PopupWindow(mListView, MATCH_PARENT, getContext().getResources().getDimensionPixelOffset(R.dimen._184sdp));
        // Keep the popup window transparent: the expanded footer behind it is the
        // only visible surface, so the version list reads as one continuous panel.
        mPopupWindow.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        mPopupWindow.setElevation(0f);
        mPopupWindow.setClippingEnabled(false);

        // Block clicking outside of the popup window
        mPopupWindow.setOutsideTouchable(true);
        mPopupWindow.setFocusable(true);
        mPopupWindow.setTouchInterceptor((v, event) -> {
            if(event.getAction() == MotionEvent.ACTION_OUTSIDE){
                hidePopup(true);
                return true;
            }
            return false;
        });


        // Animate the version panel upward when opening and downward when closing.
        // Separate transition instances keep enter and exit timing independent.
        if(Build.VERSION.SDK_INT >= Build.VERSION_CODES.M){
            mPopupEnterTransition = new Slide(Gravity.BOTTOM);
            mPopupEnterTransition.setDuration(240);
            mPopupEnterTransition.setInterpolator(new DecelerateInterpolator(1.2f));

            mPopupExitTransition = new Slide(Gravity.BOTTOM);
            mPopupExitTransition.setDuration(180);
            mPopupExitTransition.setInterpolator(new AccelerateInterpolator(1.2f));

            mPopupWindow.setEnterTransition(mPopupEnterTransition);
            mPopupWindow.setExitTransition(mPopupExitTransition);
        }

        mPopupWindow.setOnDismissListener(() -> {
            if (mBottomPanelExpanded && !mPanelCollapseRequested) {
                mPanelCollapseRequested = true;
                animateBottomPanel(false, mAnimatePanelDismiss);
            }
            mAnimatePanelDismiss = true;
        });
    }

    /**
     * Expands or collapses the existing footer as one continuous surface.
     * Its bottom edge stays attached to the screen; only its height changes.
     * The transparent PopupWindow renders the clickable version rows above it.
     */
    private void animateBottomPanel(boolean expanded, boolean animate) {
        View panel = getBottomPanelBackground();
        if (panel == null) return;

        if (mBottomPanelAnimator != null) {
            mBottomPanelAnimator.cancel();
            mBottomPanelAnimator = null;
        }

        ConstraintLayout.LayoutParams params =
                (ConstraintLayout.LayoutParams) panel.getLayoutParams();

        if (expanded && !mBottomPanelExpanded) {
            int measuredHeight = panel.getHeight();
            if (measuredHeight <= 0) {
                panel.post(() -> {
                    if (mPopupWindow != null && mPopupWindow.isShowing()) {
                        animateBottomPanel(true, animate);
                    }
                });
                return;
            }

            // Remove the spinner's top constraint and keep the original bottom anchor.
            // A fixed height then grows upward from the same bottom edge.
            mBottomPanelCollapsedHeight = measuredHeight;
            params.topToTop = ConstraintLayout.LayoutParams.UNSET;
            params.topToBottom = ConstraintLayout.LayoutParams.UNSET;
            params.height = mBottomPanelCollapsedHeight;
            mBottomPanelExpanded = true;
            panel.setLayoutParams(params);
        } else if (!expanded && !mBottomPanelExpanded) {
            return;
        }

        params = (ConstraintLayout.LayoutParams) panel.getLayoutParams();
        int currentHeight = params.height;
        int targetHeight = expanded
                ? mBottomPanelCollapsedHeight
                    + getResources().getDimensionPixelOffset(R.dimen._184sdp)
                : mBottomPanelCollapsedHeight;

        if (!animate || currentHeight == targetHeight) {
            params.height = targetHeight;
            panel.setLayoutParams(params);
            if (!expanded) restoreCollapsedBottomPanel(panel);
            return;
        }

        ValueAnimator animator = ValueAnimator.ofInt(currentHeight, targetHeight);
        animator.setDuration(expanded ? 240L : 180L);
        animator.setInterpolator(expanded
                ? new DecelerateInterpolator(1.2f)
                : new AccelerateInterpolator(1.2f));
        animator.addUpdateListener(valueAnimator -> {
            ConstraintLayout.LayoutParams currentParams =
                    (ConstraintLayout.LayoutParams) panel.getLayoutParams();
            currentParams.height = (Integer) valueAnimator.getAnimatedValue();
            panel.setLayoutParams(currentParams);
        });
        animator.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled = true;
                if (mBottomPanelAnimator == animator) mBottomPanelAnimator = null;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (mBottomPanelAnimator == animator) mBottomPanelAnimator = null;
                if (!cancelled && !expanded) restoreCollapsedBottomPanel(panel);
            }
        });
        mBottomPanelAnimator = animator;
        animator.start();
    }

    private void restoreCollapsedBottomPanel(View panel) {
        ConstraintLayout.LayoutParams params =
                (ConstraintLayout.LayoutParams) panel.getLayoutParams();
        params.topToTop = R.id.mc_version_spinner;
        params.topToBottom = ConstraintLayout.LayoutParams.UNSET;
        params.height = 0;
        panel.setLayoutParams(params);
        mBottomPanelExpanded = false;
        mPanelCollapseRequested = false;
    }

    private View getBottomPanelBackground() {
        if (mBottomPanelBackground == null) {
            View root = getRootView();
            if (root != null) {
                mBottomPanelBackground = root.findViewById(R.id._background_display_view);
            }
            if (mBottomPanelBackground != null
                    && !(mBottomPanelBackground.getLayoutParams()
                    instanceof ConstraintLayout.LayoutParams)) {
                mBottomPanelBackground = null;
            }
        }
        return mBottomPanelBackground;
    }

    private void hidePopup(boolean animate) {
        if(mPopupWindow == null) return;
        mAnimatePanelDismiss = animate;
        if (mBottomPanelExpanded && !mPanelCollapseRequested) {
            mPanelCollapseRequested = true;
            animateBottomPanel(false, animate);
        }
        if(!animate && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            mPopupWindow.setExitTransition(null);
            mPopupWindow.dismiss();
            mPopupWindow.setExitTransition(mPopupExitTransition);
        }else {
            mPopupWindow.dismiss();
        }
    }

    class ExtraAttachListener implements OnAttachStateChangeListener, ExtraListener<Void> {
        @Override
        public void onViewAttachedToWindow(@NonNull View view) {
            reloadProfiles();
            ExtraCore.addExtraListener(ExtraConstants.REFRESH_VERSION_SPINNER, this);
        }

        @Override
        public void onViewDetachedFromWindow(@NonNull View view) {
            ExtraCore.removeExtraListenerFromValue(ExtraConstants.REFRESH_VERSION_SPINNER, this);
        }

        @Override
        public boolean onValueSet(String key, @NonNull Void value) {
            post(mcVersionSpinner.this::reloadProfiles);
            ExtraCore.consumeValue(key);
            return false;
        }
    }
}

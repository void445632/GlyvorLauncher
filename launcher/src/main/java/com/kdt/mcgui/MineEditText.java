package com.kdt.mcgui;

import android.content.*;
import android.util.*;
import android.widget.EditText;

public class MineEditText extends androidx.appcompat.widget.AppCompatEditText {
	public MineEditText(Context ctx) {
		super(ctx);
		init();
	}

	public MineEditText(Context ctx, AttributeSet attrs) {
		super(ctx, attrs);
		init();
	}

	public void init() {
		setBackgroundResource(git.artdeell.mojo.R.drawable.edit_text_background);
		setTextColor(getResources().getColor(git.artdeell.mojo.R.color.primary_text));
		int pad = Math.round(12 * getResources().getDisplayMetrics().density);
		setPadding(pad, 0, pad, 0);
	}
}

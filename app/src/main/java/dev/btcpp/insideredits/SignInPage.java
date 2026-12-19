package dev.btcpp.insideredits;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Keep the main content centered and the one action within easy reach. */
final class SignInPage extends HomePage {
    private final LinearLayout center;

    SignInPage(Context context) {
        super(context);
        setGravity(Gravity.CENTER_HORIZONTAL);
        setPadding(size(20), widthFraction(.07f), size(20), widthFraction(.09f));
        center = new LinearLayout(context);
        center.setOrientation(VERTICAL);
        center.setGravity(Gravity.CENTER);
        addView(center, new LayoutParams(-1, -2, 1));
    }

    private int widthFraction(float fraction) {
        return Math.round(getResources().getDisplayMetrics().widthPixels * fraction);
    }

    void welcome(Button signIn) {
        center.addView(insiderLogo(), new LayoutParams(widthFraction(.63f), widthFraction(.235f)));
        TextView subtitle = caption("editor app", 22, false, 12);
        subtitle.setLetterSpacing(.13f);

        plain(signIn, 18);
        StateListDrawable background = new StateListDrawable();
        background.addState(new int[]{android.R.attr.state_pressed}, new ColorDrawable(0xff505050));
        background.addState(new int[]{android.R.attr.state_focused}, new ColorDrawable(0xff353535));
        background.addState(new int[]{}, new ColorDrawable(Color.BLACK));
        signIn.setBackground(background);
        signIn.setTextColor(Color.WHITE);
        signIn.setMinHeight(size(52));
        signIn.setPadding(size(20), size(8), size(20), size(8));
        Drawable symbol = getContext().getDrawable(R.drawable.ic_qr);
        symbol.setBounds(0, 0, size(19), size(19));
        signIn.setCompoundDrawablesRelative(symbol, null, null, null);
        signIn.setCompoundDrawablePadding(size(11));
        footer(signIn);
    }

    void pairing(DeviceLogin login, String insider, Button cancel) {
        Bitmap image = decodeQR(login.qr);
        if (image != null) {
            caption("Scan to sign in", 26, true, 0);
            ImageView qr = new ImageView(getContext());
            BitmapDrawable pixels = new BitmapDrawable(getResources(), image);
            pixels.setFilterBitmap(false);
            qr.setImageDrawable(pixels);
            qr.setContentDescription("Scan to open the bitcoin++ approval page");
            int side = widthFraction(.52f);
            LayoutParams params = new LayoutParams(side, side);
            params.topMargin = widthFraction(.018f);
            center.addView(qr, params);
        } else {
            caption("Enter this code at", 21, false, 0);
        }
        if (image == null || !login.verificationUri.equals("https://btcpp.dev/device"))
            caption(login.verificationUri, 20, true, 6);
        if (!Insider.DEFAULT_ORIGIN.equals(insider)) caption(insider, 17, false, 4);
        TextView code = caption(login.userCode, 30, true, 12);
        code.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        code.setLetterSpacing(.06f);
        caption("Approve only if the codes match.", 17, false, 6);
        plain(cancel, 18);
        cancel.setPaintFlags(cancel.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
        footer(cancel);
    }

    private TextView caption(String text, int sp, boolean bold, int gap) {
        TextView label = type(text, sp, bold);
        label.setGravity(Gravity.CENTER);
        label.setPadding(0, size(gap), 0, 0);
        center.addView(label, new LayoutParams(-1, -2));
        return label;
    }

    private void footer(Button action) {
        LayoutParams params = new LayoutParams(-2, -2);
        params.topMargin = widthFraction(.035f);
        addView(action, params);
    }

    private static Bitmap decodeQR(byte[] png) {
        if (png == null) return null;
        BitmapFactory.Options info = new BitmapFactory.Options();
        info.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(png, 0, png.length, info);
        if (info.outWidth != 360 || info.outHeight != 360 || !"image/png".equals(info.outMimeType))
            return null;
        return BitmapFactory.decodeByteArray(png, 0, png.length);
    }
}

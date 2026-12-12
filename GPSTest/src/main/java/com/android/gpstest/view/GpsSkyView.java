package com.android.gpstest.view;

import static com.android.gpstest.library.model.SatelliteStatus.NO_DATA;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.android.gpstest.R;
import com.android.gpstest.library.model.GnssType;
import com.android.gpstest.library.model.SatelliteStatus;
import com.android.gpstest.library.osnma.OsnmaMark;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Vista del cielo in stile strumentazione OLED: disco radar con anelli di elevazione (0°, 30°,
 * 60°), ghiera della bussola che ruota con il sensore, indice di prua fisso, satelliti con forma
 * per costellazione e colore per C/N0 (stessa scala della pagina Volo).
 *
 * Convenzione dei simboli (uguale a FlightScreen):
 *  - pieno            = usato nel fix
 *  - contorno colorato = ricevuto ma non usato
 *  - contorno grigio   = non in vista (C/N0 = 0)
 *  - anello ambra      = ricevuta anche la seconda frequenza (L5 / E5a / B2a)
 *  - sigillo verde/rosso in alto a destra dei Galileo = stato OSNMA
 */
public class GpsSkyView extends View {

    public static final float MIN_VALUE_CN0 = 10.0f;
    public static final float MAX_VALUE_CN0 = 45.0f;

    // ---- Palette Aviation OLED (stessi valori di ui/theme/CockpitTokens.kt)
    public static final int BG_DEEP = 0xFF0A0B0E;
    public static final int SURFACE_1 = 0xFF13151B;
    public static final int SURFACE_2 = 0xFF1B1F29;
    public static final int PLOT_BG = 0xFF0E1117;
    public static final int HAIRLINE = 0xFF242936;
    public static final int INK_PRIMARY = 0xFFF3F5F8;
    public static final int INK_SECONDARY = 0xFF9AA3B5;
    public static final int INK_DIM = 0xFF646D80;
    public static final int ACCENT_SKY = 0xFF4DA3FF;
    public static final int ACCENT_AMBER = 0xFFFFB020;
    public static final int ACCENT_EMERALD = 0xFF2DD48F;
    public static final int ACCENT_CRIMSON = 0xFFFF5A5F;

    /** Anello dell'orizzonte: un gradino sopra Hairline, per staccarsi dal disco */
    private static final int HORIZON = 0xFF3A4152;

    /**
     * Scala semantica C/N0, identica a cn0Color() della pagina Volo: rosso sotto 22 dB-Hz,
     * rosso → ambra fino a 30, ambra → verde fino a 40, verde sopra.
     */
    private static final float[] CN0_THRESHOLDS = {MIN_VALUE_CN0, 22f, 30f, 40f, MAX_VALUE_CN0};
    private static final int[] CN0_COLORS = {ACCENT_CRIMSON, ACCENT_CRIMSON, ACCENT_AMBER,
            ACCENT_EMERALD, ACCENT_EMERALD};

    /** Sotto questa frequenza portante il segnale è sulla seconda banda (L5 / E5a / B2a) */
    private static final double SECOND_BAND_MAX_HZ = 1.3e9;

    private static final String[] WINDS = {"N", "NE", "E", "SE", "S", "SO", "O", "NO"};

    // ---- Misure (in px, calcolate in init)
    private float mDp;
    private float mSatRadius;
    private float mBezel;        // spazio fra orizzonte e bordo della vista (tacche + cardinali)

    private Paint mDiscPaint, mRingPaint, mHorizonPaint, mCrossPaint, mTickMinorPaint,
            mTickMajorPaint, mNorthPaint, mCardinalPaint, mNorthLetterPaint, mElevLabelPaint,
            mLubberPaint, mSatFillPaint, mSatStrokePaint, mDualRingPaint, mPrnPaint,
            mPrnHaloPaint, mCornerLabelPaint, mCornerValuePaint, mCornerValueRightPaint,
            mCornerLabelRightPaint, mCenterPaint, mMessagePaint, mSealBackPaint;

    // Forme dei satelliti, centrate in (0,0) e ricostruite solo al cambio di misura
    private final Path mTrianglePath = new Path();
    private final Path mSquarePath = new Path();
    private final Path mPentagonPath = new Path();
    private final Path mHexagonPath = new Path();
    private final Path mDiamondPath = new Path();
    private final Path mOvalPath = new Path();
    private final Path mCirclePath = new Path();
    private final Path mNorthPath = new Path();
    private final RectF mTmpRect = new RectF();

    private double mOrientation = 0.0;
    private boolean mHasOrientation;
    private int mLastHeadingDeg = -1;
    private String mHeadingText = "";

    private boolean mStarted;

    private float mCn0UsedAvg = 0.0f;
    private float mCn0InViewAvg = 0.0f;

    // ---- Satelliti deduplicati (un simbolo per satellite, anche con due frequenze)
    private int mSatCount;
    private int mUsedCount;
    private int mInViewCount;
    private int[] mSvid = new int[64];
    private GnssType[] mType = new GnssType[64];
    private float[] mElev = new float[64];
    private float[] mAzim = new float[64];
    private float[] mCn0 = new float[64];
    private boolean[] mUsed = new boolean[64];
    private boolean[] mDual = new boolean[64];
    /** Ordine di disegno: prima i deboli, per ultimi gli usati più forti (restano leggibili) */
    private int[] mOrder = new int[64];

    // Buffer riusati in onDraw per evitare allocazioni a ogni giro del sensore
    private float[] mX = new float[64];
    private float[] mY = new float[64];
    private float[] mLabelBoxes = new float[64 * 4];
    private int mLabelBoxCount;
    private final String[] mPrnCache = new String[512];
    private String mUsedCountText = "0";
    private String mInViewCountText = "0";

    // Galileo OSNMA state by SVN, shown as a small seal next to the satellite
    private Map<Integer, OsnmaMark> mOsnmaMarks = Collections.emptyMap();

    private Drawable mOsnmaAuthenticatedIcon, mOsnmaFailedIcon;

    public GpsSkyView(Context context) {
        super(context);
        init(context);
    }

    public GpsSkyView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    private void init(Context context) {
        mDp = getResources().getDisplayMetrics().density;
        mSatRadius = 6.5f * mDp;
        mBezel = 30f * mDp;

        // Sigilli OSNMA ricolorati sulla palette (verde = autenticato, rosso = tag fallito)
        mOsnmaAuthenticatedIcon = tinted(context, R.drawable.ic_osnma_authenticated, ACCENT_EMERALD);
        mOsnmaFailedIcon = tinted(context, R.drawable.ic_osnma_failed, ACCENT_CRIMSON);

        mDiscPaint = fill(PLOT_BG);
        mRingPaint = stroke(HAIRLINE, 1f);
        mHorizonPaint = stroke(HORIZON, 1.25f);
        mCrossPaint = stroke(HAIRLINE, 1f);
        mTickMinorPaint = stroke(INK_DIM, 1f);
        mTickMajorPaint = stroke(INK_SECONDARY, 1.5f);
        mTickMajorPaint.setStrokeCap(Paint.Cap.ROUND);
        mNorthPaint = fill(ACCENT_CRIMSON);
        mLubberPaint = stroke(INK_PRIMARY, 2f);
        mLubberPaint.setStrokeCap(Paint.Cap.ROUND);
        mCenterPaint = fill(INK_DIM);
        mSealBackPaint = fill(PLOT_BG);

        mCardinalPaint = text(11f, INK_SECONDARY, Paint.Align.CENTER, true);
        mNorthLetterPaint = text(12f, ACCENT_CRIMSON, Paint.Align.CENTER, true);
        mElevLabelPaint = text(9f, INK_DIM, Paint.Align.LEFT, false);

        mSatFillPaint = fill(ACCENT_EMERALD);
        mSatStrokePaint = stroke(INK_DIM, 1.6f);
        mSatStrokePaint.setStrokeJoin(Paint.Join.ROUND);
        mDualRingPaint = stroke(ACCENT_AMBER, 1.4f);

        mPrnPaint = text(9.5f, INK_SECONDARY, Paint.Align.CENTER, false);
        mPrnHaloPaint = text(9.5f, PLOT_BG, Paint.Align.CENTER, false);
        mPrnHaloPaint.setStyle(Paint.Style.STROKE);
        mPrnHaloPaint.setStrokeWidth(3f * mDp);
        mPrnHaloPaint.setStrokeJoin(Paint.Join.ROUND);

        mCornerLabelPaint = text(9.5f, INK_SECONDARY, Paint.Align.LEFT, true);
        mCornerLabelPaint.setLetterSpacing(0.09f);
        mCornerLabelRightPaint = new Paint(mCornerLabelPaint);
        mCornerLabelRightPaint.setTextAlign(Paint.Align.RIGHT);
        mCornerValuePaint = text(17f, INK_PRIMARY, Paint.Align.LEFT, true);
        mCornerValueRightPaint = new Paint(mCornerValuePaint);
        mCornerValueRightPaint.setTextAlign(Paint.Align.RIGHT);

        mMessagePaint = text(12f, INK_SECONDARY, Paint.Align.CENTER, false);

        buildShapes();
        // Niente velo di evidenziazione del focus sopra lo strumento (alzava i neri di ~12 %)
        setFocusable(false);
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            setDefaultFocusHighlightEnabled(false);
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            setForceDarkAllowed(false);
        }
    }

    private Drawable tinted(Context context, int res, int color) {
        Drawable d = ContextCompat.getDrawable(context, res);
        if (d != null) {
            d = d.mutate();
            d.setTint(color);
        }
        return d;
    }

    private Paint fill(int color) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        return p;
    }

    private Paint stroke(int color, float widthDp) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(widthDp * mDp);
        p.setColor(color);
        return p;
    }

    private Paint text(float sizeSp, int color, Paint.Align align, boolean bold) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        p.setTextAlign(align);
        p.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sizeSp,
                getResources().getDisplayMetrics()));
        p.setTypeface(bold ? Typeface.create("sans-serif-medium", Typeface.NORMAL)
                : Typeface.DEFAULT);
        // Cifre tabulari: PRN, gradi e conteggi non "ballano" quando cambiano
        p.setFontFeatureSettings("tnum");
        return p;
    }

    /** Costruisce le forme per costellazione con area visiva simile fra loro */
    private void buildShapes() {
        float r = mSatRadius;

        mCirclePath.reset();
        mCirclePath.addCircle(0, 0, r, Path.Direction.CW);

        // Il triangolo a parità di raggio sembra più piccolo: lo ingrandiamo un poco
        float t = r * 1.25f;
        mTrianglePath.reset();
        mTrianglePath.moveTo(0, -t);
        mTrianglePath.lineTo(t * 0.95f, t * 0.62f);
        mTrianglePath.lineTo(-t * 0.95f, t * 0.62f);
        mTrianglePath.close();

        float q = r * 0.9f;
        mSquarePath.reset();
        mSquarePath.addRect(-q, -q, q, q, Path.Direction.CW);

        float p = r * 1.08f;
        mPentagonPath.reset();
        for (int i = 0; i < 5; i++) {
            double a = Math.toRadians(-90 + i * 72);
            float x = (float) (p * Math.cos(a));
            float y = (float) (p * Math.sin(a)) + p * 0.1f;
            if (i == 0) mPentagonPath.moveTo(x, y);
            else mPentagonPath.lineTo(x, y);
        }
        mPentagonPath.close();

        float h = r * 1.05f;
        mHexagonPath.reset();
        for (int i = 0; i < 6; i++) {
            double a = Math.toRadians(i * 60);
            float x = (float) (h * Math.cos(a));
            float y = (float) (h * Math.sin(a));
            if (i == 0) mHexagonPath.moveTo(x, y);
            else mHexagonPath.lineTo(x, y);
        }
        mHexagonPath.close();

        mDiamondPath.reset();
        mDiamondPath.moveTo(0, -r * 1.2f);
        mDiamondPath.lineTo(r * 1.2f, 0);
        mDiamondPath.lineTo(0, r * 1.2f);
        mDiamondPath.lineTo(-r * 1.2f, 0);
        mDiamondPath.close();

        mOvalPath.reset();
        mOvalPath.addOval(new RectF(-r * 1.35f, -r * 0.8f, r * 1.35f, r * 0.8f), Path.Direction.CW);

        // Indicatore del Nord: triangolo pieno che punta verso il centro, in coordinate locali
        // (punta in (0,0), base verso l'esterno lungo -y)
        float nw = 5f * mDp;
        float nh = 9f * mDp;
        mNorthPath.reset();
        mNorthPath.moveTo(0, 0);
        mNorthPath.lineTo(nw, -nh);
        mNorthPath.lineTo(-nw, -nh);
        mNorthPath.close();
    }

    public void setStarted() {
        mStarted = true;
        invalidate();
    }

    public void setStopped() {
        mStarted = false;
        invalidate();
    }

    /**
     * Sets the Galileo OSNMA state of each satellite (by SVN)
     */
    public synchronized void setOsnmaMarks(Map<Integer, OsnmaMark> marks) {
        if (!marks.equals(mOsnmaMarks)) {
            mOsnmaMarks = marks;
            invalidate();
        }
    }

    public synchronized void setStatus(List<SatelliteStatus> statuses) {
        int svInViewCount = 0;
        int svUsedCount = 0;
        float cn0InViewSum = 0.0f;
        float cn0UsedSum = 0.0f;
        mCn0InViewAvg = 0.0f;
        mCn0UsedAvg = 0.0f;

        ensureCapacity(statuses.size());
        mSatCount = 0;
        for (SatelliteStatus s : statuses) {
            // Medie C/N0 su ogni segnale, come in origine (alimentano il meter)
            if (s.getCn0DbHz() != 0.0f) {
                svInViewCount++;
                cn0InViewSum = cn0InViewSum + s.getCn0DbHz();
            }
            if (s.getUsedInFix()) {
                svUsedCount++;
                cn0UsedSum = cn0UsedSum + s.getCn0DbHz();
            }

            if (s.getElevationDegrees() == NO_DATA || s.getAzimuthDegrees() == NO_DATA) {
                continue;
            }
            boolean secondBand = s.getHasCarrierFrequency()
                    && s.getCarrierFrequencyHz() > 0
                    && s.getCarrierFrequencyHz() < SECOND_BAND_MAX_HZ;
            // Un solo simbolo per satellite: unisce L1 e L5 dello stesso SV
            int idx = -1;
            for (int i = 0; i < mSatCount; i++) {
                if (mSvid[i] == s.getSvid() && mType[i] == s.getGnssType()) {
                    idx = i;
                    break;
                }
            }
            if (idx < 0) {
                idx = mSatCount++;
                mSvid[idx] = s.getSvid();
                mType[idx] = s.getGnssType();
                mElev[idx] = s.getElevationDegrees();
                mAzim[idx] = s.getAzimuthDegrees();
                mCn0[idx] = s.getCn0DbHz();
                mUsed[idx] = s.getUsedInFix();
                mDual[idx] = false;
            } else {
                mCn0[idx] = Math.max(mCn0[idx], s.getCn0DbHz());
                mUsed[idx] = mUsed[idx] || s.getUsedInFix();
            }
            if (secondBand && s.getCn0DbHz() > 0) {
                mDual[idx] = true;
            }
        }

        if (svInViewCount > 0) {
            mCn0InViewAvg = cn0InViewSum / svInViewCount;
        }
        if (svUsedCount > 0) {
            mCn0UsedAvg = cn0UsedSum / svUsedCount;
        }

        // Conteggi per satellite (non per segnale) e ordine di disegno
        int used = 0;
        int inView = 0;
        for (int i = 0; i < mSatCount; i++) {
            if (mUsed[i]) used++;
            if (mCn0[i] > 0f) inView++;
            mOrder[i] = i;
        }
        for (int i = 1; i < mSatCount; i++) {
            int key = mOrder[i];
            int j = i - 1;
            while (j >= 0 && drawRank(mOrder[j]) > drawRank(key)) {
                mOrder[j + 1] = mOrder[j];
                j--;
            }
            mOrder[j + 1] = key;
        }
        if (used != mUsedCount || mUsedCountText == null) {
            mUsedCountText = String.valueOf(used);
        }
        if (inView != mInViewCount || mInViewCountText == null) {
            mInViewCountText = String.valueOf(inView);
        }
        mUsedCount = used;
        mInViewCount = inView;

        mStarted = true;
        invalidate();
    }

    private float drawRank(int i) {
        return (mUsed[i] ? 1000f : 0f) + mCn0[i];
    }

    private void ensureCapacity(int n) {
        if (n <= mSvid.length) {
            return;
        }
        int size = Math.max(n, mSvid.length * 2);
        mSvid = java.util.Arrays.copyOf(mSvid, size);
        mType = java.util.Arrays.copyOf(mType, size);
        mElev = java.util.Arrays.copyOf(mElev, size);
        mAzim = java.util.Arrays.copyOf(mAzim, size);
        mCn0 = java.util.Arrays.copyOf(mCn0, size);
        mUsed = java.util.Arrays.copyOf(mUsed, size);
        mDual = java.util.Arrays.copyOf(mDual, size);
        mOrder = java.util.Arrays.copyOf(mOrder, size);
        mX = new float[size];
        mY = new float[size];
        mLabelBoxes = new float[size * 2 * 4];
    }

    private String prnText(int prn) {
        if (prn >= 0 && prn < mPrnCache.length) {
            String s = mPrnCache[prn];
            if (s == null) {
                s = String.valueOf(prn);
                mPrnCache[prn] = s;
            }
            return s;
        }
        return String.valueOf(prn);
    }

    /**
     * Gets the paint color for a satellite based on provided C/N0 and the thresholds defined in this class
     *
     * @param cn0 the C/N0 to use to generate the satellite color based on signal quality
     * @return the paint color for a satellite based on provided C/N0
     */
    public synchronized int getSatelliteColor(float cn0) {
        return cn0Color(cn0);
    }

    /** Colore della scala semantica C/N0 (rosso → ambra → verde) */
    public static int cn0Color(float cn0) {
        final float[] thresholds = CN0_THRESHOLDS;
        final int[] colors = CN0_COLORS;
        int numSteps = thresholds.length;
        if (cn0 <= thresholds[0]) {
            return colors[0];
        }
        if (cn0 >= thresholds[numSteps - 1]) {
            return colors[numSteps - 1];
        }
        for (int i = 0; i < numSteps - 1; i++) {
            float threshold = thresholds[i];
            float nextThreshold = thresholds[i + 1];
            if (cn0 >= threshold && cn0 <= nextThreshold) {
                float f = (cn0 - threshold) / (nextThreshold - threshold);
                return blend(colors[i], colors[i + 1], f);
            }
        }
        return colors[numSteps - 1];
    }

    /** Colori del gradiente della barra C/N0, allineati alle soglie di [cn0Color] */
    public static int[] cn0GradientColors() {
        return CN0_COLORS.clone();
    }

    /** Posizioni (0..1) delle soglie sulla barra C/N0, fra [MIN_VALUE_CN0] e [MAX_VALUE_CN0] */
    public static float[] cn0GradientPositions() {
        float[] pos = new float[CN0_THRESHOLDS.length];
        for (int i = 0; i < pos.length; i++) {
            pos[i] = (CN0_THRESHOLDS[i] - MIN_VALUE_CN0) / (MAX_VALUE_CN0 - MIN_VALUE_CN0);
        }
        return pos;
    }

    private static int blend(int c1, int c2, float f) {
        int r = (int) (Color.red(c2) * f + Color.red(c1) * (1f - f));
        int g = (int) (Color.green(c2) * f + Color.green(c1) * (1f - f));
        int b = (int) (Color.blue(c2) * f + Color.blue(c1) * (1f - f));
        return Color.rgb(r, g, b);
    }

    // ------------------------------------------------------------------ Disegno

    @Override
    protected synchronized void onDraw(Canvas canvas) {
        final int w = getWidth();
        final int h = getHeight();
        if (w == 0 || h == 0) {
            return;
        }
        final float cx = w / 2f;
        final float cy = h / 2f;
        final float rh = Math.min(w, h) / 2f - mBezel;   // raggio dell'orizzonte (0°)
        if (rh <= 0) {
            return;
        }
        final double rot = mHasOrientation ? mOrientation : 0.0;

        drawDisc(canvas, cx, cy, rh, rot);
        drawBezel(canvas, cx, cy, rh, rot);
        drawCorners(canvas, w, h);

        if (!mStarted) {
            drawMessage(canvas, cx, cy, rh, "GNSS in pausa");
            return;
        }
        if (mSatCount == 0) {
            drawMessage(canvas, cx, cy, rh, "Ricerca satelliti…");
            return;
        }
        drawSatellites(canvas, cx, cy, rh, rot);
    }

    private float elevationToRadius(float rh, float elev) {
        float e = Math.max(0f, Math.min(90f, elev));
        return rh * (1.0f - (e / 90.0f));
    }

    private void drawDisc(Canvas c, float cx, float cy, float rh, double rot) {
        c.drawCircle(cx, cy, rh, mDiscPaint);

        // Croce N-S / E-O, ruota con la bussola
        c.save();
        c.rotate((float) -rot, cx, cy);
        c.drawLine(cx, cy - rh, cx, cy + rh, mCrossPaint);
        c.drawLine(cx - rh, cy, cx + rh, cy, mCrossPaint);
        c.restore();

        c.drawCircle(cx, cy, elevationToRadius(rh, 60f), mRingPaint);
        c.drawCircle(cx, cy, elevationToRadius(rh, 30f), mRingPaint);
        c.drawCircle(cx, cy, rh, mHorizonPaint);
        c.drawCircle(cx, cy, 2f * mDp, mCenterPaint);

        // Etichette di elevazione, fisse sullo schermo accanto all'asse verticale
        float x = cx + 4f * mDp;
        c.drawText("30°", x, cy - elevationToRadius(rh, 30f) + 11f * mDp, mElevLabelPaint);
        c.drawText("60°", x, cy - elevationToRadius(rh, 60f) + 11f * mDp, mElevLabelPaint);
    }

    private void drawBezel(Canvas c, float cx, float cy, float rh, double rot) {
        final float tickIn = rh + 3f * mDp;
        final float minorLen = 4f * mDp;
        final float majorLen = 7f * mDp;
        final float letterR = rh + 3f * mDp + majorLen + 8f * mDp;

        // Tacche ogni 10°, maggiori ogni 30°; la ghiera ruota con l'orientamento
        c.save();
        c.rotate((float) -rot, cx, cy);
        for (int b = 0; b < 360; b += 10) {
            if (b == 0) {
                continue; // al Nord c'è il triangolo rosso
            }
            boolean major = b % 30 == 0;
            c.save();
            c.rotate(b, cx, cy);
            c.drawLine(cx, cy - tickIn, cx, cy - tickIn - (major ? majorLen : minorLen),
                    major ? mTickMajorPaint : mTickMinorPaint);
            c.restore();
        }
        // Indicatore del Nord in rosso, con la punta sull'orizzonte
        c.save();
        c.translate(cx, cy - rh - 1.5f * mDp);
        c.drawPath(mNorthPath, mNorthPaint);
        c.restore();
        c.restore();

        // Punti cardinali dritti (non ruotano col testo), posizionati sulla ghiera
        for (int i = 0; i < 4; i++) {
            double a = Math.toRadians(i * 90 - rot);
            float x = (float) (cx + letterR * Math.sin(a));
            float y = (float) (cy - letterR * Math.cos(a));
            Paint p = i == 0 ? mNorthLetterPaint : mCardinalPaint;
            c.drawText(WINDS[i * 2], x, y - (p.ascent() + p.descent()) / 2f, p);
        }

        // Indice di prua fisso in alto: la direzione in cui punta il telefono
        if (mHasOrientation) {
            c.drawLine(cx, cy - rh + 4f * mDp, cx, cy - rh - 3f * mDp - majorLen, mLubberPaint);
        }
    }

    private void drawCorners(Canvas c, int w, int h) {
        final float pad = 4f * mDp;
        final float labelY = pad - mCornerLabelPaint.ascent();
        final float valueY = labelY + 4f * mDp - mCornerValuePaint.ascent();

        // In alto a destra: prua della bussola
        if (mHasOrientation) {
            c.drawText("BUSSOLA", w - pad, labelY, mCornerLabelRightPaint);
            c.drawText(mHeadingText, w - pad, valueY, mCornerValueRightPaint);
        } else {
            c.drawText("NORD IN ALTO", w - pad, labelY, mCornerLabelRightPaint);
        }

        if (!mStarted) {
            return;
        }
        // In basso: satelliti usati nel fix e ricevuti (un conteggio per satellite)
        final float bottomValueY = h - pad - mCornerValuePaint.descent();
        final float bottomLabelY = bottomValueY + mCornerValuePaint.ascent() - 4f * mDp
                - mCornerLabelPaint.descent();
        c.drawText("IN USO", pad, bottomLabelY, mCornerLabelPaint);
        c.drawText(mUsedCountText, pad, bottomValueY, mCornerValuePaint);
        c.drawText("RICEVUTI", w - pad, bottomLabelY, mCornerLabelRightPaint);
        c.drawText(mInViewCountText, w - pad, bottomValueY, mCornerValueRightPaint);
    }

    private void drawMessage(Canvas c, float cx, float cy, float rh, String text) {
        float tw = mMessagePaint.measureText(text);
        float padH = 12f * mDp;
        float half = 13f * mDp;
        float y = cy + rh * 0.5f;
        mTmpRect.set(cx - tw / 2f - padH, y - half, cx + tw / 2f + padH, y + half);
        mSealBackPaint.setColor(SURFACE_1);
        c.drawRoundRect(mTmpRect, half, half, mSealBackPaint);
        mSealBackPaint.setColor(PLOT_BG);
        c.drawText(text, cx, y - (mMessagePaint.ascent() + mMessagePaint.descent()) / 2f,
                mMessagePaint);
    }

    private void drawSatellites(Canvas c, float cx, float cy, float rh, double rot) {
        final int n = mSatCount;

        // Posizioni
        for (int i = 0; i < n; i++) {
            double a = Math.toRadians(mAzim[i] - rot);
            float r = elevationToRadius(rh, mElev[i]);
            mX[i] = (float) (cx + r * Math.sin(a));
            mY[i] = (float) (cy - r * Math.cos(a));
        }

        // Simboli: prima i deboli, gli usati forti per ultimi (sopra)
        for (int k = 0; k < n; k++) {
            int i = mOrder[k];
            drawSatellite(c, i);
        }

        // Sigilli OSNMA sopra i simboli
        mLabelBoxCount = 0;
        for (int k = 0; k < n; k++) {
            int i = mOrder[k];
            if (mType[i] == GnssType.GALILEO) {
                drawOsnmaMark(c, i);
            }
        }

        // Etichette PRN: i satelliti più importanti scelgono per primi il posto libero
        for (int k = n - 1; k >= 0; k--) {
            int i = mOrder[k];
            drawPrnLabel(c, i, n);
        }
    }

    private Path shapeFor(GnssType type) {
        switch (type) {
            case GLONASS:
                return mSquarePath;
            case QZSS:
                return mHexagonPath;
            case BEIDOU:
                return mPentagonPath;
            case GALILEO:
                return mTrianglePath;
            case IRNSS:
                return mOvalPath;
            case SBAS:
                return mDiamondPath;
            case NAVSTAR:
            default:
                return mCirclePath;
        }
    }

    private void drawSatellite(Canvas c, int i) {
        Path shape = shapeFor(mType[i]);
        float cn0 = mCn0[i];
        c.save();
        c.translate(mX[i], mY[i]);

        if (mDual[i]) {
            c.drawCircle(0, 0, mSatRadius + 4.5f * mDp, mDualRingPaint);
        }

        if (cn0 == 0.0f) {
            // Non in vista: sagoma vuota grigia
            mSatFillPaint.setColor(PLOT_BG);
            c.drawPath(shape, mSatFillPaint);
            mSatStrokePaint.setColor(INK_DIM);
            mSatStrokePaint.setStrokeWidth(1.2f * mDp);
            c.drawPath(shape, mSatStrokePaint);
        } else if (mUsed[i]) {
            // Usato nel fix: pieno, con un filo scuro che lo separa dai vicini
            mSatFillPaint.setColor(cn0Color(cn0));
            c.drawPath(shape, mSatFillPaint);
            mSatStrokePaint.setColor(PLOT_BG);
            mSatStrokePaint.setStrokeWidth(1f * mDp);
            c.drawPath(shape, mSatStrokePaint);
        } else {
            // Ricevuto ma non usato: contorno colorato
            mSatFillPaint.setColor(PLOT_BG);
            c.drawPath(shape, mSatFillPaint);
            mSatStrokePaint.setColor(cn0Color(cn0));
            mSatStrokePaint.setStrokeWidth(1.7f * mDp);
            c.drawPath(shape, mSatStrokePaint);
        }
        c.restore();
    }

    /**
     * Draws a small seal at the upper right of a Galileo satellite: green with a check mark if its
     * navigation data is authenticated, red with an exclamation mark if tags failed
     */
    private void drawOsnmaMark(Canvas c, int i) {
        OsnmaMark mark = mOsnmaMarks.get(mSvid[i]);
        if (mark == null) {
            return;
        }
        Drawable icon = mark == OsnmaMark.AUTHENTICATED
                ? mOsnmaAuthenticatedIcon
                : mOsnmaFailedIcon;
        if (icon == null) {
            return;
        }
        int size = (int) (12f * mDp);
        float left = mX[i] + mSatRadius * 0.55f;
        float top = mY[i] - mSatRadius * 0.55f - size;
        c.drawCircle(left + size / 2f, top + size / 2f, size * 0.52f, mSealBackPaint);
        icon.setBounds((int) left, (int) top, (int) left + size, (int) top + size);
        icon.draw(c);
        addBox(left, top, left + size, top + size);
    }

    private void drawPrnLabel(Canvas c, int i, int n) {
        String text = prnText(mSvid[i]);
        float tw = mPrnPaint.measureText(text);
        float th = mPrnPaint.descent() - mPrnPaint.ascent();
        float gap = mSatRadius + (mDual[i] ? 7.0f : 2.5f) * mDp;
        float x = mX[i];
        float y = mY[i];

        // Candidati: sotto, sopra, destra, sinistra
        float bestCx = x;
        float bestTop = y + gap;
        for (int cand = 0; cand < 4; cand++) {
            float lcx;
            float top;
            switch (cand) {
                case 0:
                    lcx = x;
                    top = y + gap;
                    break;
                case 1:
                    lcx = x;
                    top = y - gap - th;
                    break;
                case 2:
                    lcx = x + gap + tw / 2f;
                    top = y - th / 2f;
                    break;
                default:
                    lcx = x - gap - tw / 2f;
                    top = y - th / 2f;
                    break;
            }
            float l = lcx - tw / 2f;
            float r = lcx + tw / 2f;
            float b = top + th;
            if (!collides(l, top, r, b, i, n)) {
                bestCx = lcx;
                bestTop = top;
                break;
            }
        }
        addBox(bestCx - tw / 2f, bestTop, bestCx + tw / 2f, bestTop + th);

        float baseline = bestTop - mPrnPaint.ascent();
        int color;
        if (mCn0[i] == 0f) {
            color = INK_DIM;
        } else if (mUsed[i]) {
            color = INK_PRIMARY;
        } else {
            color = INK_SECONDARY;
        }
        mPrnPaint.setColor(color);
        c.drawText(text, bestCx, baseline, mPrnHaloPaint);
        c.drawText(text, bestCx, baseline, mPrnPaint);
    }

    /** Vero se il rettangolo tocca un'etichetta già messa o il simbolo di un altro satellite */
    private boolean collides(float l, float t, float r, float b, int self, int n) {
        for (int k = 0; k < mLabelBoxCount; k++) {
            int o = k * 4;
            if (l < mLabelBoxes[o + 2] && r > mLabelBoxes[o] && t < mLabelBoxes[o + 3]
                    && b > mLabelBoxes[o + 1]) {
                return true;
            }
        }
        float sr = mSatRadius + 1f * mDp;
        for (int j = 0; j < n; j++) {
            if (j == self) {
                continue;
            }
            if (l < mX[j] + sr && r > mX[j] - sr && t < mY[j] + sr && b > mY[j] - sr) {
                return true;
            }
        }
        return false;
    }

    private void addBox(float l, float t, float r, float b) {
        int o = mLabelBoxCount * 4;
        if (o + 4 > mLabelBoxes.length) {
            mLabelBoxes = java.util.Arrays.copyOf(mLabelBoxes, mLabelBoxes.length * 2 + 8);
        }
        mLabelBoxes[o] = l;
        mLabelBoxes[o + 1] = t;
        mLabelBoxes[o + 2] = r;
        mLabelBoxes[o + 3] = b;
        mLabelBoxCount++;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        // Quadrato largo quanto lo schermo (#124), ma in orizzontale non più alto dell'85 % del
        // display: il disco resta centrato e intero senza scorrere
        int specSize = MeasureSpec.getSize(widthMeasureSpec);
        int maxHeight = (int) (getResources().getDisplayMetrics().heightPixels * 0.85f);
        setMeasuredDimension(specSize, Math.min(specSize, maxHeight));
    }

    public void onOrientationChanged(double orientation, double tilt) {
        mOrientation = orientation;
        mHasOrientation = true;
        int deg = (int) Math.round(((orientation % 360) + 360) % 360) % 360;
        if (deg != mLastHeadingDeg) {
            mLastHeadingDeg = deg;
            mHeadingText = deg + "° " + WINDS[(int) Math.round(deg / 45.0) % 8];
        }
        invalidate();
    }

    /**
     * Returns the average signal strength (C/N0) for satellites that are in view of the device (i.e., value is not 0), or 0 if the average can't be calculated
     * @return the average signal strength (C/N0) for satellites that are in view of the device (i.e., value is not 0), or 0 if the average can't be calculated
     */
    public synchronized float getCn0InViewAvg() {
        return mCn0InViewAvg;
    }

    /**
     * Returns the average signal strength (C/N0) for satellites that are being used to calculate a location fix, or 0 if the average can't be calculated
     * @return the average signal strength (C/N0) for satellites that are being used to calculate a location fix, or 0 if the average can't be calculated
     */
    public synchronized float getCn0UsedAvg() {
        return mCn0UsedAvg;
    }
}

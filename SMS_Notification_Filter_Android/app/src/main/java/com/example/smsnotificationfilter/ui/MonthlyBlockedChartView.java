package com.example.smsnotificationfilter.ui;

import com.example.smsnotificationfilter.filter.BlockedStats;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure Android Canvas bar chart displaying monthly blocked SMS notification counts
 * in Persian/Jalali months with interactive bar selection.
 */
public final class MonthlyBlockedChartView extends View {
    public interface OnMonthSelectedListener {
        void onMonthSelected(BlockedStats.MonthlyEntry entry);
    }

    private final List<BlockedStats.MonthlyEntry> entries = new ArrayList<>();
    private final List<RectF> barTouchRects = new ArrayList<>();
    private int selectedIndex = -1;
    private OnMonthSelectedListener listener;

    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint axisLabelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint monthLabelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint monthLabelActivePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint valueLabelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint emptyBarPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint selectedBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF barRect = new RectF();
    private final RectF highlightRect = new RectF();

    private float density;

    public MonthlyBlockedChartView(Context context) {
        super(context);
        init(context);
    }

    public MonthlyBlockedChartView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public MonthlyBlockedChartView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        density = context.getResources().getDisplayMetrics().density;

        gridPaint.setColor(0xFFE2E8F0);
        gridPaint.setStrokeWidth(1f * density);
        gridPaint.setStyle(Paint.Style.STROKE);

        axisLabelPaint.setColor(0xFF94A3B8);
        axisLabelPaint.setTextSize(10f * density);
        axisLabelPaint.setTextAlign(Paint.Align.RIGHT);

        monthLabelPaint.setColor(0xFF64748B);
        monthLabelPaint.setTextSize(11f * density);
        monthLabelPaint.setTextAlign(Paint.Align.CENTER);

        monthLabelActivePaint.setColor(0xFF0F766E);
        monthLabelActivePaint.setTextSize(11.5f * density);
        monthLabelActivePaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        monthLabelActivePaint.setTextAlign(Paint.Align.CENTER);

        valueLabelPaint.setColor(0xFF0F172A);
        valueLabelPaint.setTextSize(11f * density);
        valueLabelPaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        valueLabelPaint.setTextAlign(Paint.Align.CENTER);

        emptyBarPaint.setColor(0xFFE2E8F0);
        emptyBarPaint.setStyle(Paint.Style.FILL);

        selectedBgPaint.setColor(0x140F766E);
        selectedBgPaint.setStyle(Paint.Style.FILL);
    }

    public void setOnMonthSelectedListener(OnMonthSelectedListener listener) {
        this.listener = listener;
    }

    public void setData(List<BlockedStats.MonthlyEntry> newEntries) {
        entries.clear();
        if (newEntries != null) {
            entries.addAll(newEntries);
        }
        // Default selection to the current month (last entry in chronological order)
        selectedIndex = entries.isEmpty() ? -1 : entries.size() - 1;
        invalidate();
        notifySelection();
    }

    public BlockedStats.MonthlyEntry getSelectedEntry() {
        if (selectedIndex >= 0 && selectedIndex < entries.size()) {
            return entries.get(selectedIndex);
        }
        return null;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int desiredHeight = Math.round(216f * density);
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int height = resolveSize(desiredHeight, heightMeasureSpec);
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        barTouchRects.clear();
        if (entries.isEmpty()) return;

        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) return;

        boolean compactMode = entries.size() > 6;
        float topPad = 24f * density;
        float bottomPad = 34f * density;
        float leftPad = 8f * density;
        float rightAxisWidth = 30f * density;

        float plotLeft = leftPad;
        float plotRight = width - rightAxisWidth;
        float plotTop = topPad;
        float plotBottom = height - bottomPad;
        float plotHeight = Math.max(1f, plotBottom - plotTop);
        float plotWidth = Math.max(1f, plotRight - plotLeft);

        int maxCount = 0;
        for (BlockedStats.MonthlyEntry e : entries) {
            if (e.count > maxCount) maxCount = e.count;
        }
        int axisMax = computeAxisMax(maxCount);

        // Draw 3 horizontal gridlines (0, mid, max)
        int[] gridValues = new int[]{0, axisMax / 2, axisMax};
        for (int val : gridValues) {
            float ratio = axisMax > 0 ? (float) val / axisMax : 0f;
            float y = plotBottom - (ratio * plotHeight);
            canvas.drawLine(plotLeft, y, plotRight, y, gridPaint);
            canvas.drawText(
                    toPersianDigits(String.valueOf(val)),
                    width - (2f * density),
                    y + (3.5f * density),
                    axisLabelPaint);
        }

        int count = entries.size();
        float slotWidth = plotWidth / count;
        float maxBarWidth = compactMode ? (16f * density) : (30f * density);
        float barWidth = Math.min(maxBarWidth, slotWidth * 0.56f);
        float cornerRadius = Math.min(8f * density, barWidth * 0.45f);
        float minZeroHeight = 4f * density;

        monthLabelPaint.setTextSize((compactMode ? 9.5f : 11f) * density);
        monthLabelActivePaint.setTextSize((compactMode ? 10f : 11.5f) * density);
        valueLabelPaint.setTextSize((compactMode ? 9.5f : 11f) * density);

        // RTL visual order: oldest on the right, current month on the left
        for (int i = 0; i < count; i++) {
            BlockedStats.MonthlyEntry entry = entries.get(i);
            int visualSlot = (count - 1) - i;
            float centerX = plotLeft + (visualSlot * slotWidth) + (slotWidth * 0.5f);
            boolean isSelected = (i == selectedIndex);

            RectF touchRect = new RectF(
                    plotLeft + (visualSlot * slotWidth),
                    0f,
                    plotLeft + ((visualSlot + 1) * slotWidth),
                    height);
            barTouchRects.add(touchRect);

            if (isSelected) {
                highlightRect.set(
                        centerX - (slotWidth * 0.42f),
                        plotTop - (12f * density),
                        centerX + (slotWidth * 0.42f),
                        height - (4f * density));
                canvas.drawRoundRect(highlightRect, 10f * density, 10f * density, selectedBgPaint);
            }

            float barTop;
            if (entry.count > 0 && axisMax > 0) {
                float barHeight = Math.max(8f * density, ((float) entry.count / axisMax) * plotHeight);
                barTop = plotBottom - barHeight;
                barRect.set(centerX - (barWidth * 0.5f), barTop,
                        centerX + (barWidth * 0.5f), plotBottom);

                int topColor;
                int bottomColor;
                if (isSelected || entry.currentMonth) {
                    topColor = 0xFF14B8A6;
                    bottomColor = 0xFF0F766E;
                } else {
                    topColor = 0xFF5EEAD4;
                    bottomColor = 0xFF0EA5A4;
                }
                barPaint.setShader(new LinearGradient(
                        centerX, barTop, centerX, plotBottom,
                        topColor, bottomColor, Shader.TileMode.CLAMP));
                canvas.drawRoundRect(barRect, cornerRadius, cornerRadius, barPaint);
            } else {
                barTop = plotBottom - minZeroHeight;
                barRect.set(centerX - (barWidth * 0.5f), barTop,
                        centerX + (barWidth * 0.5f), plotBottom);
                canvas.drawRoundRect(barRect, cornerRadius, cornerRadius, emptyBarPaint);
            }

            // Value above bar (always show for non-zero, or for selected/6-month mode)
            if (entry.count > 0 || !compactMode || isSelected) {
                valueLabelPaint.setColor(entry.count > 0
                        ? (isSelected ? 0xFF0F766E : 0xFF0F172A)
                        : 0xFF94A3B8);
                canvas.drawText(
                        toPersianDigits(String.valueOf(entry.count)),
                        centerX,
                        barTop - (6f * density),
                        valueLabelPaint);
            }

            // Month name below axis
            String label = compactMode ? entry.shortName : entry.fullName;
            canvas.drawText(
                    label,
                    centerX,
                    plotBottom + (18f * density),
                    (isSelected || entry.currentMonth) ? monthLabelActivePaint : monthLabelPaint);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_UP && !entries.isEmpty()) {
            float x = event.getX();
            for (int i = 0; i < barTouchRects.size() && i < entries.size(); i++) {
                RectF rect = barTouchRects.get(i);
                if (x >= rect.left && x <= rect.right) {
                    if (selectedIndex != i) {
                        selectedIndex = i;
                        invalidate();
                        notifySelection();
                    }
                    performClick();
                    return true;
                }
            }
        }
        return event.getAction() == MotionEvent.ACTION_DOWN || super.onTouchEvent(event);
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    private void notifySelection() {
        if (listener != null && selectedIndex >= 0 && selectedIndex < entries.size()) {
            listener.onMonthSelected(entries.get(selectedIndex));
        }
    }

    private static int computeAxisMax(int maxCount) {
        if (maxCount <= 4) return 4;
        if (maxCount <= 10) return 10;
        if (maxCount <= 20) return 20;
        if (maxCount <= 50) return ((maxCount + 9) / 10) * 10;
        return ((maxCount + 19) / 20) * 20;
    }

    private static String toPersianDigits(String input) {
        if (input == null) return "";
        StringBuilder out = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c >= '0' && c <= '9') {
                out.append((char) ('۰' + (c - '0')));
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }
}

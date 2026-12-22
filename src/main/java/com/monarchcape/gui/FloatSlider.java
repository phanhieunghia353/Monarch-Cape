package com.monarchcape.gui;

import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;

/** A slider over an arbitrary range that applies its value while it is being dragged. */
class FloatSlider extends AbstractSliderButton {
    private final float min;
    private final float max;
    private final DoubleFunction<Component> label;
    private final DoubleConsumer onChange;

    FloatSlider(
            int x, int y, int width, int height,
            float current, float min, float max,
            DoubleFunction<Component> label, DoubleConsumer onChange
    ) {
        super(x, y, width, height, Component.empty(), Mth.clamp((current - min) / (max - min), 0.0f, 1.0f));
        this.min = min;
        this.max = max;
        this.label = label;
        this.onChange = onChange;
        this.updateMessage();
    }

    private double scaledValue() {
        return Mth.lerp(this.value, this.min, this.max);
    }

    @Override
    protected void updateMessage() {
        this.setMessage(this.label.apply(scaledValue()));
    }

    @Override
    protected void applyValue() {
        this.onChange.accept(scaledValue());
    }
}

package com.shiver.mmceu.api.resource;

import java.util.function.Consumer;

@FunctionalInterface
public interface ResourceTopFormatter<H> {
    void format(H handler, Consumer<String> lineSink);
}

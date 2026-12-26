package com.siproxygo.bisat;

import java.util.function.BiConsumer;

public interface GoGlueFactory {

    GoGlue create(String configJson, BiConsumer<String, String> onEvent) throws Exception;
}

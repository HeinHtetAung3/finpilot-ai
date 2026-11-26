package com.finpilot.common.storage;

import java.util.Set;

/**
 * Implemented by every module that keeps files in {@link DocumentStorage}: which storage keys its rows still point to.
 * The orphan sweep deletes only files that no module claims, so storage needs no knowledge of the modules' tables.
 */
public interface DocumentReferences {

    Set<String> keysInUse();
}

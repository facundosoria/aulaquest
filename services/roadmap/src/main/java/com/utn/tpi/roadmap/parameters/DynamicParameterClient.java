package com.utn.tpi.roadmap.parameters;

import com.fasterxml.jackson.databind.JsonNode;

/** Cold-start port; business readers never invoke HTTP. */
public interface DynamicParameterClient {

    /** Reads the current parameter list with a technical service token.
     * @return raw array, preserving JSON types and remote versions
     */
    JsonNode currentValues();
}

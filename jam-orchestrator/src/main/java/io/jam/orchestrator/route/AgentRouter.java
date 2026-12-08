package io.jam.orchestrator.route;

import io.jam.common.extension.SPI;

/**
 * Chooses the model for a request. {@code default} follows the configured provider/model;
 * {@code auto} scores the configured model profiles by their tags.
 */
@SPI("default")
public interface AgentRouter {

    RoutedModel route(RoutingContext context);
}

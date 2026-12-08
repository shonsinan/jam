package io.jam.ui;

import java.util.List;

/**
 * Callback interface that allows the agent runtime to interact with the user mid-conversation.
 *
 * <p>The UI layer implements this interface to provide confirmation dialogs, choice selection,
 * and free-form input. When the agent needs user confirmation (e.g. before running a dangerous
 * tool) or wants to ask a clarifying question, it calls the appropriate method on this handler.
 *
 * <p>All methods are synchronous and should block the calling thread until the user responds.
 * Implementations are responsible for offloading to the UI thread and waiting for the result.
 */
public interface InteractionHandler {

    /**
     * Ask the user to confirm a proposed action.
     *
     * @param title   short title shown in the dialog header
     * @param message detailed description of what will happen
     * @return {@code true} if the user approved, {@code false} otherwise
     */
    boolean confirm(String title, String message);

    /**
     * Ask the user to select one option from a list.
     *
     * @param title   short title
     * @param message detailed prompt
     * @param options available choices
     * @return the selected option, or {@code null} if the user cancelled
     */
    String choose(String title, String message, List<String> options);

    /**
     * Ask the user for free-form text input.
     *
     * @param title   short title
     * @param message detailed prompt
     * @return the user's input, or {@code null} if cancelled
     */
    String ask(String title, String message);
}

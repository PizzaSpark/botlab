package dev.botlab;

/**
 * One line of the sidebar.
 *
 * @param text  what the line says, without colors
 * @param score the number at its right end, or empty if the server hides it
 */
public record SidebarLine(String text, String score) {
}

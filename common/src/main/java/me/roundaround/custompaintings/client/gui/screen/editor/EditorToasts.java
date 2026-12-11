package me.roundaround.custompaintings.client.gui.screen.editor;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.network.chat.Component;

public final class EditorToasts {
  private static final SystemToast.SystemToastId SAVED = new SystemToast.SystemToastId();
  private static final SystemToast.SystemToastId SAVE_FAILED = new SystemToast.SystemToastId();
  private static final SystemToast.SystemToastId OPEN_FAILED = new SystemToast.SystemToastId();
  private static final SystemToast.SystemToastId REPLACE_FAILED = new SystemToast.SystemToastId();
  private static final SystemToast.SystemToastId SPLIT = new SystemToast.SystemToastId();
  private static final SystemToast.SystemToastId CONVERTED = new SystemToast.SystemToastId();
  private static final SystemToast.SystemToastId CONVERT_FAILED = new SystemToast.SystemToastId();
  private static final SystemToast.SystemToastId INSTALLED = new SystemToast.SystemToastId();
  private static final SystemToast.SystemToastId INSTALL_FAILED = new SystemToast.SystemToastId();
  private static final SystemToast.SystemToastId LIBRARY = new SystemToast.SystemToastId();
  private static final SystemToast.SystemToastId LIBRARY_FAILED = new SystemToast.SystemToastId();

  public static void saved(Minecraft minecraft, String fileName) {
    SystemToast.addOrUpdate(minecraft.gui.toastManager(), SAVED,
        Component.translatable("custompaintings.editor.toast.saved"), Component.literal(fileName));
  }

  public static void split(Minecraft minecraft, int count, String fileName) {
    SystemToast.addOrUpdate(minecraft.gui.toastManager(), SPLIT,
        Component.translatable(count == 1 ? "custompaintings.editor.toast.split.one" : "custompaintings.editor.toast.split",
            count, fileName),
        Component.translatable("custompaintings.editor.toast.split.open"));
  }

  public static void saveFailed(Minecraft minecraft, String fileName, String message) {
    SystemToast.addOrUpdate(minecraft.gui.toastManager(), SAVE_FAILED,
        Component.translatable("custompaintings.editor.toast.saveFailed", fileName), Component.literal(message));
  }

  public static void openFailed(Minecraft minecraft, String fileName, String message) {
    SystemToast.addOrUpdate(minecraft.gui.toastManager(), OPEN_FAILED,
        Component.translatable("custompaintings.editor.toast.openFailed", fileName), Component.literal(message));
  }

  public static void replaceFailed(Minecraft minecraft, String fileName, Component problem) {
    SystemToast.addOrUpdate(minecraft.gui.toastManager(), REPLACE_FAILED,
        Component.translatable("custompaintings.editor.toast.replaceFailed", fileName), problem);
  }

  public static void converted(Minecraft minecraft, String fileName, String targetName, int skipped) {
    SystemToast.addOrUpdate(minecraft.gui.toastManager(), CONVERTED,
        Component.translatable("custompaintings.editor.toast.converted", fileName),
        skipped == 0 ? Component.translatable("custompaintings.editor.toast.converted.to", targetName) : leftOut(skipped));
  }

  public static void convertedAll(Minecraft minecraft, int count, int skipped, String folder) {
    SystemToast.addOrUpdate(minecraft.gui.toastManager(), CONVERTED,
        count == 1
            ? Component.translatable("custompaintings.editor.toast.convertedAll.one")
            : Component.translatable("custompaintings.editor.toast.convertedAll", count),
        skipped == 0 ? Component.translatable("custompaintings.editor.toast.convertedAll.to", folder) : leftOut(skipped));
  }

  public static void convertFailed(Minecraft minecraft, String fileName, String message) {
    SystemToast.addOrUpdate(minecraft.gui.toastManager(), CONVERT_FAILED,
        Component.translatable("custompaintings.editor.toast.convertFailed", fileName), Component.literal(message));
  }

  public static void convertAllFailed(Minecraft minecraft, int count) {
    SystemToast.addOrUpdate(minecraft.gui.toastManager(), CONVERT_FAILED,
        count == 1
            ? Component.translatable("custompaintings.editor.toast.convertAllFailed.one")
            : Component.translatable("custompaintings.editor.toast.convertAllFailed", count),
        Component.translatable("custompaintings.editor.toast.convertAllFailed.log"));
  }

  public static void olderCopies(Minecraft minecraft, int worlds) {
    SystemToast.addOrUpdate(minecraft.gui.toastManager(), INSTALLED,
        Component.translatable("custompaintings.editor.toast.olderCopies"),
        worlds == 1
            ? Component.translatable("custompaintings.editor.toast.olderCopies.one")
            : Component.translatable("custompaintings.editor.toast.olderCopies.many", worlds));
  }

  public static void installed(Minecraft minecraft, String packName, int worlds, boolean updated) {
    SystemToast.addOrUpdate(minecraft.gui.toastManager(), INSTALLED,
        Component.translatable(
            updated ? "custompaintings.editor.toast.updated" : "custompaintings.editor.toast.installed", packName),
        worlds == 1
            ? Component.translatable("custompaintings.editor.toast.installed.one")
            : Component.translatable("custompaintings.editor.toast.installed.many", worlds));
  }

  public static void installFailed(Minecraft minecraft, String packName, int worlds) {
    SystemToast.addOrUpdate(minecraft.gui.toastManager(), INSTALL_FAILED,
        worlds == 1
            ? Component.translatable("custompaintings.editor.toast.installFailed.one", packName)
            : Component.translatable("custompaintings.editor.toast.installFailed", packName, worlds),
        Component.translatable("custompaintings.editor.toast.convertAllFailed.log"));
  }

  public static void addedToLibrary(Minecraft minecraft, int count) {
    SystemToast.addOrUpdate(minecraft.gui.toastManager(), LIBRARY,
        count == 1
            ? Component.translatable("custompaintings.editor.toast.added.one")
            : Component.translatable("custompaintings.editor.toast.added", count),
        Component.translatable("custompaintings.editor.toast.added.where"));
  }

  public static void savedToLibrary(Minecraft minecraft, String packName) {
    SystemToast.addOrUpdate(minecraft.gui.toastManager(), LIBRARY,
        Component.translatable("custompaintings.editor.toast.savedToLibrary", packName),
        Component.translatable("custompaintings.editor.toast.added.where"));
  }

  public static void deletedFromLibrary(Minecraft minecraft, String packName) {
    SystemToast.addOrUpdate(minecraft.gui.toastManager(), LIBRARY,
        Component.translatable("custompaintings.editor.toast.deleted", packName),
        Component.translatable("custompaintings.editor.toast.deleted.where"));
  }

  public static void libraryFailed(Minecraft minecraft, Component title, String message) {
    SystemToast.addOrUpdate(minecraft.gui.toastManager(), LIBRARY_FAILED, title, Component.literal(message));
  }

  private static Component leftOut(int skipped) {
    return skipped == 1
        ? Component.translatable("custompaintings.editor.toast.converted.leftOut.one")
        : Component.translatable("custompaintings.editor.toast.converted.leftOut", skipped);
  }

  private EditorToasts() {
  }
}

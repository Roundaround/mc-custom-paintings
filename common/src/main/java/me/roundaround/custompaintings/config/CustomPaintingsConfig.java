package me.roundaround.custompaintings.config;

import me.roundaround.custompaintings.generated.Constants;
import me.roundaround.trove.config.ConfigPath;
import me.roundaround.trove.config.manage.ModConfigImpl;
import me.roundaround.trove.config.manage.store.GameScopedFileStore;
import me.roundaround.trove.config.option.BooleanConfigOption;
import me.roundaround.trove.config.option.IntConfigOption;
import me.roundaround.trove.config.option.StringConfigOption;
import me.roundaround.trove.config.option.StringListConfigOption;

public class CustomPaintingsConfig extends ModConfigImpl implements GameScopedFileStore {
  private static CustomPaintingsConfig instance = null;

  public static CustomPaintingsConfig getInstance() {
    if (instance == null) {
      instance = new CustomPaintingsConfig();
    }
    return instance;
  }

  public BooleanConfigOption overrideRenderDistance;
  public IntConfigOption renderDistanceScale;
  public BooleanConfigOption cacheImages;
  public IntConfigOption cacheTtl;
  public BooleanConfigOption silenceAllConvertPrompts;
  public BooleanConfigOption renderArtworkOnItems;
  public BooleanConfigOption renderVanillaArtworkOnItems;
  public StringListConfigOption editorRecentPacks;
  public StringConfigOption editorLastFolder;

  private CustomPaintingsConfig() {
    super(Constants.MOD_ID, "game");
  }

  @Override
  protected void registerOptions() {
    this.overrideRenderDistance = this.buildRegistration(BooleanConfigOption.yesNoBuilder(ConfigPath.of(
            "overrideRenderDistance")).setComment("Override vanilla render distance").setDefaultValue(false).build())
        .clientOnly()
        .commit();

    this.renderDistanceScale = this.buildRegistration(IntConfigOption.sliderBuilder(ConfigPath.of(
        "renderDistanceScale"))
        .setComment("Render distance scale")
        .setDefaultValue(16)
        .setMinValue(1)
        .setMaxValue(64)
        .setStep(4)
        .build()).clientOnly().commit();

    this.cacheImages = this.buildRegistration(BooleanConfigOption.yesNoBuilder(ConfigPath.of("cacheImages"))
        .setComment("Cache images from the server locally")
        .setDefaultValue(true)
        .build()).clientOnly().commit();

    this.cacheTtl = this.buildRegistration(IntConfigOption.builder(ConfigPath.of("cacheTtl"))
        .setComment("Number of days to retain cached images")
        .setDefaultValue(14)
        .setMinValue(1)
        .setMaxValue(10000)
        .onUpdate((option) -> option.setDisabled(!this.cacheImages.getPendingValue()))
        .build()).clientOnly().commit();

    this.silenceAllConvertPrompts = this.buildRegistration(BooleanConfigOption.yesNoBuilder(ConfigPath.of(
            "silenceAllConvertPrompts"))
        .setComment("Silence all legacy pack conversion prompts")
        .setDefaultValue(false)
        .build()).clientOnly().commit();

    this.renderArtworkOnItems = this.buildRegistration(BooleanConfigOption.yesNoBuilder(ConfigPath.of(
            "renderArtworkOnItems"))
        .setComment("Render the artwork on custom painting items")
        .setDefaultValue(true)
        .build()).clientOnly().commit();

    this.renderVanillaArtworkOnItems = this.buildRegistration(BooleanConfigOption.yesNoBuilder(ConfigPath.of(
            "renderVanillaArtworkOnItems"))
        .setComment("Render the artwork on vanilla painting items")
        .setDefaultValue(true)
        .build()).clientOnly().commit();

    this.editorRecentPacks = this.buildRegistration(StringListConfigOption.builder(ConfigPath.of(
            "editorRecentPacks"))
        .setComment("Packs recently opened or saved in the pack editor")
        .hideFromConfigScreen()
        .build()).clientOnly().commit();

    this.editorLastFolder = this.buildRegistration(StringConfigOption.builder(ConfigPath.of("editorLastFolder"))
        .setComment("Folder the pack editor's file dialogs last used")
        .setDefaultValue("")
        .hideFromConfigScreen()
        .build()).clientOnly().commit();
  }
}

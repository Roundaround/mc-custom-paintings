package me.roundaround.custompaintings.client.registry;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import me.roundaround.custompaintings.CustomPaintingsMod;
import me.roundaround.custompaintings.client.render.model.ItemModelBaker;
import me.roundaround.custompaintings.client.texture.BasicTextureSprite;
import me.roundaround.custompaintings.config.CustomPaintingsConfig;
import me.roundaround.custompaintings.entity.decoration.painting.PaintingData;
import me.roundaround.custompaintings.generated.Constants;
import me.roundaround.custompaintings.mixin.ModelManagerAccessor;
import me.roundaround.custompaintings.mixin.SpriteLoaderAccessor;
import me.roundaround.custompaintings.resource.file.Image;
import me.roundaround.custompaintings.util.CustomId;
import me.roundaround.trove.event.ClientLifecycle;
import me.roundaround.trove.util.PathAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.data.models.model.ItemModelUtils;
import net.minecraft.client.renderer.item.ClientItem;
import net.minecraft.client.renderer.item.ItemModel;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.client.resources.metadata.animation.FrameSize;
import net.minecraft.client.resources.model.ModelDebugName;
import net.minecraft.client.resources.model.ModelDiscovery;
import net.minecraft.client.resources.model.ResolvedModel;
import net.minecraft.client.resources.model.UnbakedModel;
import net.minecraft.client.resources.model.cuboid.CuboidModel;
import net.minecraft.client.resources.model.cuboid.ItemModelGenerator;
import net.minecraft.client.resources.model.cuboid.MissingCuboidModel;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.client.resources.model.sprite.MaterialBaker;
import net.minecraft.client.resources.model.sprite.SpriteGetter;
import net.minecraft.client.resources.model.sprite.SpriteId;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import org.jetbrains.annotations.Nullable;

import javax.imageio.ImageIO;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Supplier;

public final class ItemManager {
  public static final Identifier PAINTING_ITEM_TEXTURE_ID = Identifier.fromNamespaceAndPath(
      Constants.MOD_ID,
      "textures/atlas/items.png"
  );

  private static final Image HOOK_IMAGE = generateItemHookImage();
  private static final Identifier VANILLA_TEXTURE = Identifier.withDefaultNamespace("textures/item/painting.png");
  private static final Identifier VANILLA_ID = Identifier.fromNamespaceAndPath(Constants.MOD_ID, "item/painting");

  private static ItemManager instance = null;

  private final Minecraft client;
  private final TextureAtlas atlas;
  private final HashSet<CustomId> spriteIds = new HashSet<>();
  private final HashMap<CustomId, Image> generated = new HashMap<>();
  private final HashSet<CustomId> usesVanilla = new HashSet<>();
  private final ArrayList<PaintingData> paintings = new ArrayList<>();
  private final MaterialBakerImpl materialBaker = new MaterialBakerImpl();
  private final SpriteGetterImpl spriteGetter = new SpriteGetterImpl();

  private boolean atlasInitialized = false;
  private Function<CustomId, Image> baseImageSupplier = ItemManager::emptyBaseImageSupplier;
  private AtomicReference<CompletableFuture<Void>> buildFuture = new AtomicReference<>();

  private ItemManager(Minecraft client) {
    this.client = client;
    this.atlas = new TextureAtlas(PAINTING_ITEM_TEXTURE_ID);
    this.client.getTextureManager().register(this.atlas.location(), this.atlas);

    ClientLifecycle.onStop(() -> {
      if (Minecraft.getInstance() == this.client) {
        this.close();
      }
    });
  }

  public Identifier getAtlasId() {
    return this.atlas.location();
  }

  public TextureAtlasSprite getMissingSprite() {
    try {
      return this.atlas.getSprite(MissingTextureAtlasSprite.getLocation());
    } catch (IllegalStateException e) {
      // In single player we will (usually) initialize the atlas before the first
      // render. In multiplayer and potentially in single player on slower PCs
      // however, first render could come before we receive the summary packet and
      // initialize the atlas. In those cases, atlas.getSprite throws an exception. If
      // it does, simply build the sprite atlas and try again.
      if (!this.atlasInitialized) {
        this.build();
        return this.getMissingSprite();
      } else {
        throw new RuntimeException(e);
      }
    }
  }

  public TextureAtlasSprite getVanillaSprite() {
    try {
      return this.atlas.getSprite(VANILLA_ID);
    } catch (IllegalStateException e) {
      // See comment in getMissingSprite about atlas initialization
      if (!this.atlasInitialized) {
        this.build();
        return this.getVanillaSprite();
      } else {
        throw new RuntimeException(e);
      }
    }
  }

  public TextureAtlasSprite getSprite(PaintingData painting) {
    return this.getSprite(painting.id());
  }

  public TextureAtlasSprite getSprite(CustomId paintingId) {
    return this.getItemSprite(getItemId(paintingId));
  }

  public TextureAtlasSprite getSprite(Identifier textureId) {
    return this.getItemSprite(CustomId.from(textureId));
  }

  public void build(Collection<PaintingData> paintings, Function<CustomId, Image> imageSupplier) {
    this.paintings.clear();
    this.paintings.addAll(paintings);
    this.baseImageSupplier = imageSupplier;
    this.build();
  }

  public void rebuild() {
    this.build();
  }

  public void close() {
    CompletableFuture<Void> future = this.buildFuture.getAndSet(null);
    if (future != null) {
      future.cancel(false);
    }

    this.atlas.clearTextureData();
    this.spriteIds.clear();
    this.generated.clear();
    this.paintings.clear();
    this.atlasInitialized = false;
    this.baseImageSupplier = ItemManager::emptyBaseImageSupplier;
  }

  private TextureAtlasSprite getItemSprite(CustomId id) {
    if (this.usesVanilla.contains(id)) {
      return this.getVanillaSprite();
    }
    if (!this.spriteIds.contains(id)) {
      CustomPaintingsMod.LOGGER.warn("Sprite not found for {}", id);
      return this.getMissingSprite();
    }
    return this.atlas.getSprite(id.toIdentifier());
  }

  private void build() {
    ArrayList<SpriteContents> sprites = new ArrayList<>();
    sprites.add(MissingTextureAtlasSprite.create());
    sprites.add(BasicTextureSprite.fetch(this.client, VANILLA_ID, VANILLA_TEXTURE));

    HashSet<String> loadededHashes = new HashSet<>();
    ArrayList<CompletableFuture<GeneratedImage>> generateFutures = new ArrayList<>();

    CacheData data = this.loadCacheData();
    final long now = Util.getEpochMillis();
    final long expired = now - getTtlMs();

    this.paintings.forEach((painting) -> {
      CustomId paintingId = painting.id();
      CustomId itemId = CustomId.from(getItemModelId(paintingId));
      Image generatedImage = this.generated.get(itemId);
      if (generatedImage != null) {
        this.getSpriteContents(painting, generatedImage).ifPresent(sprites::add);
        return;
      }

      Image baseImage = this.baseImageSupplier.apply(paintingId);
      if (isEmpty(baseImage)) {
        this.usesVanilla.add(itemId);
        return;
      }

      LoadResult result = this.loadOrScheduleGeneration(data, expired, painting, baseImage);
      if (result.sprite != null) {
        sprites.add(result.sprite);
      } else {
        this.usesVanilla.add(itemId);
      }
      if (result.generateFuture != null) {
        generateFutures.add(result.generateFuture);
      }
    });

    for (String hash : loadededHashes) {
      CacheFile file = data.hashes().get(hash);
      if (file == null || file.isExpired(expired)) {
        continue;
      }
      file.setLastAccess(now);
    }

    this.saveCacheData(data);

    this.atlas.upload(((SpriteLoaderAccessor) SpriteLoader.create(this.atlas)).invokeStitch(
        sprites,
        0,
        Util.backgroundExecutor()
    ));
    this.spriteIds.clear();
    this.spriteIds.addAll(sprites.stream().map(SpriteContents::name).map(CustomId::from).toList());

    this.bakeModels();

    this.atlasInitialized = true;

    if (generateFutures.isEmpty()) {
      return;
    }

    this.buildFuture.updateAndGet((previousFuture) -> {
      if (previousFuture != null) {
        previousFuture.cancel(false);
      }

      return CompletableFuture.allOf(generateFutures.toArray(CompletableFuture[]::new)).thenRunAsync(
          () -> {
            this.onGenerationCompleted(generateFutures.stream().map(CompletableFuture::join).toList());
          }, this.client
      );
    });
  }

  private LoadResult loadOrScheduleGeneration(CacheData data, long expired, PaintingData painting, Image baseImage) {
    Supplier<LoadResult> generate = () -> new LoadResult(
        null,
        false,
        CompletableFuture.supplyAsync(() -> this.generateImage(painting, baseImage), Util.backgroundExecutor())
    );

    if (!CustomPaintingsConfig.getInstance().cacheImages.getPendingValue()) {
      return generate.get();
    }

    String baseHash = baseImage.hash();
    CacheFile file = data.hashes().get(baseHash);

    if (file == null || file.isExpired(expired)) {
      return generate.get();
    }

    Image image = loadImage(getCacheDir(), file.hash());
    if (isEmpty(image)) {
      return generate.get();
    }

    return new LoadResult(this.getSpriteContents(painting, image).orElse(null), true, null);
  }

  private void bakeModels() {
    HashMap<Identifier, UnbakedModel> unbakedModels = new HashMap<>();
    unbakedModels.put(Identifier.withDefaultNamespace("item/generated"), getGeneratedItemModel());

    HashMap<Identifier, ClientItem> itemAssets = new HashMap<>();
    this.paintings.forEach((painting) -> {
      Identifier id = getItemModelId(painting.id());

      JsonObject json = new JsonObject();
      json.addProperty("parent", "minecraft:item/generated");
      JsonObject textures = new JsonObject();
      textures.addProperty("layer0", id.toString());
      json.add("textures", textures);
      CuboidModel unbakedModel = CuboidModel.fromStream(new StringReader(json.toString()));

      unbakedModels.put(id, unbakedModel);
      itemAssets.put(id, new ClientItem(ItemModelUtils.plainModel(id), ClientItem.Properties.DEFAULT));
    });

    ModelDiscovery collector = new ModelDiscovery(unbakedModels, MissingCuboidModel.missingModel());
    collector.addSpecialModel(ItemModelGenerator.GENERATED_ITEM_MODEL_ID, new ItemModelGenerator());
    itemAssets.forEach((id, asset) -> collector.addRoot(asset.model()));
    ResolvedModel missingModel = collector.missingModel();
    Map<Identifier, ResolvedModel> simpleModels = collector.resolve();

    ItemModelBaker baker = new ItemModelBaker(itemAssets, simpleModels, missingModel);
    Map<Identifier, ItemModel> bakedModels = baker.bake(this.materialBaker, this.spriteGetter);

    ModelManagerAccessor accessor = (ModelManagerAccessor) this.client.getModelManager();
    HashMap<Identifier, ItemModel> itemModels = new HashMap<>(accessor.getBakedItemStackModels());
    itemModels.putAll(bakedModels);
    accessor.setBakedItemStackModels(itemModels);
  }

  private void onGenerationCompleted(List<GeneratedImage> generated) {
    CacheData data = this.loadCacheData();
    final long now = Util.getEpochMillis();
    Path cacheDir = getCacheDir();

    try {
      if (Files.notExists(cacheDir)) {
        Files.createDirectories(cacheDir);
      }
    } catch (IOException e) {
      CustomPaintingsMod.LOGGER.warn("Failed to create cache directory", e);

      generated.forEach((generatedImage) -> {
        String baseHash = generatedImage.baseHash();
        Image image = generatedImage.image();
        if (baseHash == null || isEmpty(image)) {
          return;
        }
        this.generated.put(generatedImage.paintingId(), generatedImage.image());
      });

      this.build();
      this.generated.clear();
      return;
    }

    generated.forEach((generatedImage) -> {
      String baseHash = generatedImage.baseHash();
      Image image = generatedImage.image();
      if (baseHash == null || isEmpty(image)) {
        return;
      }

      CustomId id = getItemId(generatedImage.paintingId());
      String hash = image.hash();
      this.generated.put(id, image);
      data.hashes().put(baseHash, new CacheFile(hash, now));

      try {
        ImageIO.write(image.toBufferedImage(), "png", cacheDir.resolve(hash + ".png").toFile());
      } catch (IOException e) {
        CustomPaintingsMod.LOGGER.warn("Failed to save item image to cache: {}", hash, e);
      }

      this.usesVanilla.remove(id);
    });

    this.saveCacheData(data);
    this.build();
  }

  private GeneratedImage generateImage(PaintingData painting, Image baseImage) {
    if (isEmpty(baseImage)) {
      return new GeneratedImage(painting.id(), null, Image.empty());
    }

    int minWidth = 9;
    int maxWidth = 13;
    int minHeight = 8;
    int maxHeight = 12;
    int blockWidth = painting.width();
    int blockHeight = painting.height();

    float scale = Math.min(maxWidth / (float) blockWidth, maxHeight / (float) blockHeight);
    int width = Math.max(minWidth, Mth.floor(blockWidth * scale));
    int height = Math.max(minHeight, Mth.floor(blockHeight * scale));

    int tx = Mth.ceil((16 - width) / 2f);
    int ty = 2 + Mth.ceil((13 - height) / 2f);

    Image image = baseImage.apply(
        Image.Operation.scale(
            width,
            height,
            Image.Resampler.combine(0.2f, Image.Resampler.EDGE_WEIGHTED, Image.Resampler.NEAREST_NEIGHBOR_FRAME_PRESERVING)
        ),
        Image.Operation.resize(16, 16),
        Image.Operation.translate(tx, ty),
        Image.Operation.embed(HOOK_IMAGE, 6, ty - 3),
        new Image.Operation() {
          @Override
          public Component getName() {
            return Component.nullToEmpty("Shadow");
          }

          @Override
          public Image.Hashless apply(Image.Hashless source) {
            int minX = tx;
            int maxX = minX + width - 1;

            ArrayList<Image.Color> colors = new ArrayList<>();
            int sampleY = height - 1 + ty;
            for (int x = minX; x <= maxX; x++) {
              Image.Color color = source.getPixel(x, sampleY);
              if (color.getAlphaFloat() > 0.5f) {
                colors.add(color.removeAlpha());
              }
            }
            Image.Color shadow = Image.Color.average(colors).darken(0.15f);

            int[] pixels = source.copyPixels();
            for (int x = minX; x <= maxX; x++) {
              pixels[Image.getIndex(source.height(), x, sampleY + 1)] = shadow.getARGB();
            }
            return new Image.Hashless(pixels, source.width(), source.height());
          }
        }
    );

    return new GeneratedImage(painting.id(), baseImage.hash(), image);
  }

  private Optional<SpriteContents> getSpriteContents(PaintingData painting, Image image) {
    return this.getSpriteContents(getItemId(painting.id()), image);
  }

  private Optional<SpriteContents> getSpriteContents(CustomId id, Image image) {
    if (isEmpty(image)) {
      return Optional.empty();
    }
    NativeImage nativeImage = image.toNativeImage();
    return Optional.of(new SpriteContents(
        id.toIdentifier(),
        new FrameSize(image.width(), image.height()),
        nativeImage
    ));
  }

  private CacheData loadCacheData() {
    // TODO: Some kind of mutex/lock

    Path dataFile = getDataFile(getCacheDir());

    if (Files.notExists(dataFile) || !Files.isRegularFile(dataFile)) {
      return CacheData.empty();
    }

    CompoundTag nbt;
    try {
      nbt = NbtIo.readCompressed(dataFile, NbtAccounter.unlimitedHeap());
    } catch (IOException e) {
      CustomPaintingsMod.LOGGER.warn("Failed to load cache data");
      return CacheData.empty();
    }

    return CacheData.fromNbt(nbt);
  }

  private void saveCacheData(CacheData data) {
    // TODO: Some kind of mutex/lock

    try {
      Path cacheDir = getCacheDir();
      if (Files.notExists(cacheDir)) {
        Files.createDirectories(cacheDir);
      }

      Path dataFile = getDataFile(cacheDir);
      NbtIo.writeCompressed(data.toNbt(), dataFile);
    } catch (IOException e) {
      CustomPaintingsMod.LOGGER.warn("Failed to save item image cache data", e);
    }
  }

  public static ItemManager getInstance() {
    if (instance == null) {
      instance = new ItemManager(Minecraft.getInstance());
    }
    return instance;
  }

  public static Identifier getItemModelId(CustomId id) {
    return Identifier.fromNamespaceAndPath(Constants.MOD_ID, "item/" + id.pack() + "/" + id.resource());
  }

  public static void runBackgroundClean() {
    CompletableFuture.runAsync(
        () -> {
          try {
            Path dataFile = getDataFile(getCacheDir());

            if (Files.notExists(dataFile) || !Files.isRegularFile(dataFile)) {
              return;
            }

            CompoundTag nbt = NbtIo.readCompressed(dataFile, NbtAccounter.unlimitedHeap());
            CacheData data = CacheData.fromNbt(nbt);

            trimExpired(data);
          } catch (Exception ignored) {
            // TODO: Handle exception
          }
        }, Util.ioPool()
    );
  }

  private static CustomId getItemId(CustomId paintingId) {
    return CustomId.from(getItemModelId(paintingId));
  }

  private static Image generateItemHookImage() {
    Image.Color[] pixels = new Image.Color[5 * 3];
    for (int i = 0; i < pixels.length; i++) {
      pixels[i] = Image.Color.transparent();
    }

    pixels[Image.getIndex(3, 2, 0)] = new Image.Color(99, 99, 99, 255);
    pixels[Image.getIndex(3, 1, 1)] = new Image.Color(99, 99, 99, 255);
    pixels[Image.getIndex(3, 2, 1)] = new Image.Color(53, 53, 53, 255);
    pixels[Image.getIndex(3, 3, 1)] = new Image.Color(53, 53, 53, 255);
    pixels[Image.getIndex(3, 0, 2)] = new Image.Color(53, 53, 53, 255);
    pixels[Image.getIndex(3, 1, 2)] = new Image.Color(53, 53, 53, 255);
    pixels[Image.getIndex(3, 3, 2)] = new Image.Color(38, 38, 38, 255);
    pixels[Image.getIndex(3, 4, 2)] = new Image.Color(53, 53, 53, 255);
    return Image.fromPixels(pixels, 5, 3);
  }

  private static UnbakedModel getGeneratedItemModel() {
    JsonObject json = new JsonObject();
    json.addProperty("parent", "builtin/generated");
    json.addProperty("gui_light", "front");
    JsonObject display = new JsonObject();
    display.add("ground", genDisplayJsonObject(0, 0, 0, 0, 2, 0, 0.5f, 0.5f, 0.5f));
    display.add("head", genDisplayJsonObject(0, 180, 0, 0, 13, 7, 1, 1, 1));
    display.add("thirdperson_righthand", genDisplayJsonObject(0, 0, 0, 0, 3, 1, 0.55f, 0.55f, 0.55f));
    display.add("firstperson_righthand", genDisplayJsonObject(0, -90, 25, 1.13f, 3.2f, 1.13f, 0.68f, 0.68f, 0.68f));
    display.add("fixed", genDisplayJsonObject(0, 180, 0, 0, 0, 0, 1, 1, 1));
    json.add("display", display);
    return CuboidModel.fromStream(new StringReader(json.toString()));
  }

  private static JsonObject genDisplayJsonObject(float... values) {
    if (values.length != 9) {
      throw new IllegalArgumentException("Values must contain 9 values");
    }

    JsonArray rotation = new JsonArray();
    rotation.add(values[0]);
    rotation.add(values[1]);
    rotation.add(values[2]);

    JsonArray translation = new JsonArray();
    translation.add(values[3]);
    translation.add(values[4]);
    translation.add(values[5]);

    JsonArray scale = new JsonArray();
    scale.add(values[6]);
    scale.add(values[7]);
    scale.add(values[8]);

    JsonObject display = new JsonObject();
    display.add("rotation", rotation);
    display.add("translation", translation);
    display.add("scale", scale);

    return display;
  }

  private static Path getCacheDir() {
    return PathAccessor.get()
        .getGameDir()
        .resolve("data")
        .resolve(Constants.MOD_ID)
        .resolve("cache")
        .resolve("items");
  }

  private static Path getDataFile(Path cacheDir) {
    return cacheDir.resolve("data.dat");
  }

  private static void deleteImage(Path cacheDir, String hash) throws IOException {
    Path path = cacheDir.resolve(hash + ".png");
    if (Files.notExists(path) || !Files.isRegularFile(path)) {
      return;
    }
    Files.delete(path);
  }

  private static Image loadImage(Path cacheDir, String hash) {
    Path path = cacheDir.resolve(hash + ".png");
    if (Files.notExists(path) || !Files.isRegularFile(path)) {
      return Image.empty();
    }

    try {
      return Image.read(Files.newInputStream(path));
    } catch (IOException e) {
      return Image.empty();
    }
  }

  private static long getTtlMs() {
    return 1000L * 60 * 60 * 24 * CustomPaintingsConfig.getInstance().cacheTtl.getValue();
  }

  private static void trimExpired(CacheData data) {
    Path cacheDir = getCacheDir();
    final long now = Util.getEpochMillis();
    final long ttl = getTtlMs();
    final long expired = now - ttl;

    if (Files.notExists(cacheDir)) {
      return;
    }

    Path dataFile = getDataFile(cacheDir);

    try (DirectoryStream<Path> directoryStream = Files.newDirectoryStream(cacheDir)) {
      directoryStream.forEach((path) -> {
        if (path.equals(dataFile)) {
          return;
        }

        String filename = path.getFileName().toString();
        if (!filename.toLowerCase().endsWith(".png")) {
          return;
        }

        String hash = filename.substring(0, filename.length() - 4);

        CacheFile file = data.hashes().get(hash);
        if (file == null || file.lastAccess() < expired) {
          try {
            deleteImage(cacheDir, hash);
            data.hashes().remove(hash);
          } catch (IOException e) {
            CustomPaintingsMod.LOGGER.warn(String.format("Failed to delete stale cached item image %s.png", hash), e);
          }
          return;
        }
      });
    } catch (IOException e) {
      CustomPaintingsMod.LOGGER.warn("Failed to access item image cache directory for cleaning", e);
      return;
    }

    try {
      NbtIo.writeCompressed(data.toNbt(), dataFile);
    } catch (IOException e) {
      CustomPaintingsMod.LOGGER.warn("Failed to write trimmed item iamge cache data file", e);
    }
  }

  private static boolean isEmpty(Image image) {
    return image == null || image.isEmpty();
  }

  private static Image emptyBaseImageSupplier(CustomId id) {
    return Image.empty();
  }

  private record CacheData(int version, HashMap<String, CacheFile> hashes) {
    public static final String NBT_VERSION = "Version";
    public static final String NBT_HASHES = "Hashes";
    public static final Codec<CacheData> CODEC = RecordCodecBuilder.create((instance) -> instance.group(
        Codec.INT.fieldOf(NBT_VERSION).forGetter(CacheData::version),
        Codec.unboundedMap(Codec.STRING, CacheFile.CODEC)
            .xmap(HashMap::new, Function.identity())
            .fieldOf(NBT_HASHES)
            .forGetter(CacheData::hashes)
    ).apply(instance, CacheData::new));

    public static CacheData empty() {
      return new CacheData(1, new HashMap<>());
    }

    public static CacheData fromNbt(CompoundTag nbt) {
      try {
        return CODEC.parse(NbtOps.INSTANCE, nbt).getPartialOrThrow();
      } catch (Exception e) {
        return CacheData.empty();
      }
    }

    public CompoundTag toNbt() {
      return (CompoundTag) CODEC.encodeStart(NbtOps.INSTANCE, this).getOrThrow();
    }
  }

  private static final class CacheFile {
    public static final String NBT_HASH = "Hash";
    public static final String NBT_LAST_ACCESS = "LastAccess";
    public static final Codec<CacheFile> CODEC = RecordCodecBuilder.create((instance) -> instance.group(
        Codec.STRING.fieldOf(
            NBT_HASH).forGetter(CacheFile::hash),
        Codec.LONG.fieldOf(NBT_LAST_ACCESS).forGetter(CacheFile::lastAccess)
    ).apply(instance, CacheFile::new));

    private final String hash;
    private long lastAccess;

    private CacheFile(String hash, long lastAccess) {
      this.hash = hash;
      this.lastAccess = lastAccess;
    }

    public String hash() {
      return this.hash;
    }

    public long lastAccess() {
      return this.lastAccess;
    }

    public void setLastAccess(long lastAccess) {
      this.lastAccess = lastAccess;
    }

    public boolean isExpired(long expired) {
      return this.lastAccess <= expired;
    }

    @Override
    public boolean equals(Object obj) {
      if (obj == this) {
        return true;
      }
      if (obj == null || obj.getClass() != this.getClass()) {
        return false;
      }
      var that = (CacheFile) obj;
      return Objects.equals(this.hash, that.hash) && this.lastAccess == that.lastAccess;
    }

    @Override
    public int hashCode() {
      return Objects.hash(this.hash, this.lastAccess);
    }
  }

  private record LoadResult(@Nullable SpriteContents sprite,
                            boolean loadedFromCache,
                            @Nullable CompletableFuture<GeneratedImage> generateFuture) {
  }

  private record GeneratedImage(CustomId paintingId, String baseHash, Image image) {
  }

  private class MaterialBakerImpl implements MaterialBaker {
    @Override
    public Material.Baked get(Material material, ModelDebugName model) {
      return new Material.Baked(ItemManager.this.getSprite(material.sprite()), material.forceTranslucent());
    }

    @Override
    public Material.Baked reportMissingReference(String name, ModelDebugName model) {
      return new Material.Baked(ItemManager.this.getMissingSprite(), false);
    }
  }

  private class SpriteGetterImpl implements SpriteGetter {
    @Override
    public TextureAtlasSprite get(SpriteId id) {
      return ItemManager.this.getSprite(id.texture());
    }
  }
}

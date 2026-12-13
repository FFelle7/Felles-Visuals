# What does one animated cape cost?

[ClothBench.java](ClothBench.java) calls the production [solver](../src/main/java/dev/felle/visuals/cosmetics/ClothSim.java) with a 33.33 ms frame interval. It uses the two step limits from the [renderer](../src/main/java/dev/felle/visuals/cosmetics/ClothCapeRenderer.java). Each solver gets steady airflow and reverses its turn direction every 50 updates.

| Case | Steps taken per update | Median | p95 |
| --- | ---: | ---: | ---: |
| In world, limit 12 | 4 | 260.4 µs | 272.4 µs |
| Menu preview, limit 2 | 2 | 130.1 µs | 141.7 µs |

The preview advances 16.67 ms of cloth motion for every 33.33 ms of elapsed time. That explains the lower cost. At a steady 60 FPS both paths need only two steps, so this cap alone should provide no savings there.

## Method

Windows, AMD Ryzen 5 5600X, Temurin 25.0.5+8. One JVM, one thread, one 11 × 17 cloth per case. Each case warms up for 20 batches and records 60. The order alternates each batch. Each entry in the [raw CSV](cloth.csv) is elapsed time divided by 100 updates. The median averages the middle two sorted entries and p95 is entry 57 of 60. Batching hides individual spikes. These timings exclude Minecraft, drawing, driver work and GPU time.

From the project root with JDK 25 on PATH, run the following without Gradle or game dependencies.

```sh
javac -d build/bench src/main/java/dev/felle/visuals/cosmetics/ClothSim.java benchmarks/ClothBench.java
java -cp build/bench ClothBench
```

## Measuring a whole frame

The separate [shadow route harness](../src/clothWeatherSmoke/java/dev/felle/visuals/weatherqa/ShadowRoutes.java) walks a forest and village with shadows off, on, on and off after warmup. Run `./gradlew runShadowSmokeClient -PshadowRoutes` with the game visible. The client writes `build/shadow-smoke/shadow-benchmark.csv`. The table above only covers cloth. No shadow route results are claimed here.

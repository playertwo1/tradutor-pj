package br.com.notefael.tradutorpj

/**
 * Categoria JUnit para benchmarks locais com medições de tempo real (`System.nanoTime()`).
 * Excluída por padrão das tarefas de teste unitário no CI; execute explicitamente com
 * `./gradlew :app:testDebugUnitTest -PexecutarBenchmarks=true`.
 */
interface BenchmarkLocal

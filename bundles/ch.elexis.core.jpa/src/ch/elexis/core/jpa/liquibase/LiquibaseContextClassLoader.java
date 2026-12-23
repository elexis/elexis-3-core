package ch.elexis.core.jpa.liquibase;

/**
 * Liquibase (embedded in this bundle, see Bundle-ClassPath) loads its services
 * (e.g. <code>liquibase.logging.LogService</code>) with
 * {@link java.util.ServiceLoader} via the thread context class loader. Outside
 * of Equinox's default context class loader (e.g. the Tycho 5 test runtime)
 * that loader does not see the embedded <code>META-INF/services</code>, and
 * Liquibase fails with "Cannot find default log service". Run Liquibase calls
 * with this bundle's class loader as context class loader.
 */
final class LiquibaseContextClassLoader {

	@FunctionalInterface
	interface Body<T, E extends Exception> {
		T run() throws E;
	}

	private LiquibaseContextClassLoader() {
	}

	static <T, E extends Exception> T run(Body<T, E> body) throws E {
		Thread thread = Thread.currentThread();
		ClassLoader previous = thread.getContextClassLoader();
		thread.setContextClassLoader(LiquibaseContextClassLoader.class.getClassLoader());
		try {
			return body.run();
		} finally {
			thread.setContextClassLoader(previous);
		}
	}
}

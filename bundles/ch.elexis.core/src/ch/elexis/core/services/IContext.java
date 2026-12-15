package ch.elexis.core.services;

import java.util.Optional;
import java.util.Set;

import ch.elexis.core.model.Deleteable;
import ch.elexis.core.model.Identifiable;

public interface IContext {

	String ACTIVE_USERCONTACT = "ch.elexis.core.services.icontext.active.usercontact";

	String STATION_IDENTIFIER = "ch.elexis.core.services.icontext.stationidentifier";

	/**
	 * Get a string identifying this station (do not use the $ sign within the
	 * id).<br>
	 * If multiple instances are run on a station, the stationId has to append the
	 * instance number with <code>$</code>.<br>
	 * For example: first instance <code>stationId</code>, second instance
	 * <code>stationId$2</code>
	 *
	 * @return
	 */
	public String getStationIdentifier();

	/**
	 * Get an {@link Object} identified by its type from the context.
	 *
	 * @param clazz
	 * @return
	 */
	public <T> Optional<T> getTyped(Class<T> clazz);

	/**
	 * Set an {@link Object} identified by its type in the context.
	 *
	 * @param object must not be <code>null</code>
	 */
	public void setTyped(Object object);

	/**
	 * Remove the object set for the type clazz from the context.
	 *
	 * @param clazz
	 */
	void removeTyped(Class<?> clazz);

	/**
	 * Get an {@link Object} identified by the name from the context.
	 *
	 * @param name
	 * @return
	 */
	public Optional<?> getNamed(String name);

	/**
	 * Set an {@link Object} identified by the name from the context.
	 *
	 * @param name
	 * @param object
	 */
	public void setNamed(String name, Object object);

	/**
	 * Base model interfaces that must not be used as typed context key.
	 */
	Set<String> BASE_MODEL_INTERFACES = Set.of(Identifiable.class.getName(), Deleteable.class.getName());

	/**
	 * Get the model interface of the given object, used as key for
	 * {@link #setTyped(Object)} and {@link #getTyped(Class)}. Any direct interface
	 * of the object's class that resides in a <code>*.model</code> package (core or
	 * contributed model bundles) is considered a model interface, except the base
	 * interfaces in {@link #BASE_MODEL_INTERFACES}.
	 *
	 * @param object the object, must not be <code>null</code>
	 * @return the model interface, or {@link Optional#empty()} if the object does
	 *         not implement a model interface
	 */
	static Optional<Class<?>> getModelInterface(Object object) {
		for (Class<?> interfaze : object.getClass().getInterfaces()) {
			String name = interfaze.getName();
			if (name.contains(".model.") && !name.contains("Identifiable") && !BASE_MODEL_INTERFACES.contains(name)) { // $NON-NLS-1$
				return Optional.of(interfaze);
			}
		}
		return Optional.empty();
	}
}

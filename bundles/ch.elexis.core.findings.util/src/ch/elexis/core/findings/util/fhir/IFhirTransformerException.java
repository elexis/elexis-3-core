package ch.elexis.core.findings.util.fhir;

import java.util.List;

public class IFhirTransformerException extends RuntimeException {

	private static final long serialVersionUID = 1470937277085473595L;

	private final String severity;
	private final int code;
	private final List<String> expression;

	public IFhirTransformerException(String severity, String message, int code) {
		this(severity, message, code, List.of());
	}

	/**
	 * @param expression FHIR path expressions of the fields causing the failure,
	 *                   e.g. {@code ["ChargeItem.quantity"]}; mapped to
	 *                   {@code OperationOutcome.issue.expression} by the FHIR
	 *                   server layer
	 */
	public IFhirTransformerException(String severity, String message, int code, List<String> expression) {
		super(message);
		this.severity = severity;
		this.code = code;
		this.expression = expression == null ? List.of() : List.copyOf(expression);
	}

	public String getSeverity() {
		return severity;
	}

	public int getCode() {
		return code;
	}

	public List<String> getExpression() {
		return expression;
	}

}

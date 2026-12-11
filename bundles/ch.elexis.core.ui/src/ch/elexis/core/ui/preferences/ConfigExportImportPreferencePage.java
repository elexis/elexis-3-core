package ch.elexis.core.ui.preferences;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.apache.commons.lang3.StringUtils;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.preference.PreferencePage;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.SelectionAdapter;
import org.eclipse.swt.events.SelectionEvent;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.FileDialog;
import org.eclipse.swt.widgets.Group;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Text;
import org.eclipse.ui.IWorkbench;
import org.eclipse.ui.IWorkbenchPreferencePage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.JsonObject;

import ch.elexis.core.ac.EvACE;
import ch.elexis.core.ac.Right;
import ch.elexis.core.l10n.Messages;
import ch.elexis.core.model.IConfig;
import ch.elexis.core.model.IContact;
import ch.elexis.core.model.IUser;
import ch.elexis.core.model.IUserConfig;
import ch.elexis.core.preferences.ConfigJsonUtil;
import ch.elexis.core.services.IQuery.COMPARATOR;
import ch.elexis.core.services.holder.AccessControlServiceHolder;
import ch.elexis.core.services.holder.ConfigServiceHolder;
import ch.elexis.core.services.holder.ContextServiceHolder;
import ch.elexis.core.services.holder.CoreModelServiceHolder;

/**
 * Preference page to export configuration entries (global {@code config} table or
 * per-user {@code userconfig} table) to a JSON file and import them back. The
 * file format is identical to the myElexis REST API
 * ({@code /api/v1/management/config}, format {@code json-tree}), so files can be
 * exchanged with the REST API in both directions. An optional whitelist text file
 * (one key per line, {@code #} comments, trailing {@code /} = prefix) restricts
 * which entries are transferred.
 * <p>
 * The page is registered without an {@code aclallow:all} keyword reference, so it
 * is only visible to users with the ict-administrator or poweruser role (see
 * {@code AccessControlUiEventHandler}); a runtime right check is done as well.
 * </p>
 */
public class ConfigExportImportPreferencePage extends PreferencePage implements IWorkbenchPreferencePage {

	private static final Logger LOG = LoggerFactory.getLogger(ConfigExportImportPreferencePage.class);

	private Button btnScopeGlobal;
	private Button btnScopeUser;
	private Combo comboUsers;
	private Text txtWhitelist;
	private Button btnDryRun;

	private List<IUser> users = new ArrayList<>();

	public ConfigExportImportPreferencePage() {
		setDescription(Messages.ConfigExportImport_Description);
	}

	@Override
	public void init(IWorkbench workbench) {
	}

	@Override
	protected Control createContents(Composite parent) {
		Composite composite = new Composite(parent, SWT.NONE);
		composite.setLayout(new GridLayout(3, false));
		composite.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));

		Group grpScope = new Group(composite, SWT.NONE);
		grpScope.setText(Messages.ConfigExportImport_Scope);
		grpScope.setLayout(new GridLayout(1, false));
		grpScope.setLayoutData(new GridData(SWT.FILL, SWT.TOP, true, false, 3, 1));
		btnScopeGlobal = new Button(grpScope, SWT.RADIO);
		btnScopeGlobal.setText(Messages.ConfigExportImport_ScopeGlobal);
		btnScopeGlobal.setSelection(true);
		btnScopeUser = new Button(grpScope, SWT.RADIO);
		btnScopeUser.setText(Messages.ConfigExportImport_ScopeUser);
		btnScopeUser.addSelectionListener(new SelectionAdapter() {
			@Override
			public void widgetSelected(SelectionEvent e) {
				updateEnablement();
			}
		});
		btnScopeGlobal.addSelectionListener(new SelectionAdapter() {
			@Override
			public void widgetSelected(SelectionEvent e) {
				updateEnablement();
			}
		});

		new Label(composite, SWT.NONE).setText(Messages.ConfigExportImport_User);
		comboUsers = new Combo(composite, SWT.READ_ONLY | SWT.DROP_DOWN);
		comboUsers.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false, 2, 1));
		loadUsers();

		new Label(composite, SWT.NONE).setText(Messages.ConfigExportImport_Whitelist);
		txtWhitelist = new Text(composite, SWT.BORDER);
		txtWhitelist.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
		Button btnBrowseWhitelist = new Button(composite, SWT.PUSH);
		btnBrowseWhitelist.setText(Messages.ConfigExportImport_Browse);
		btnBrowseWhitelist.addSelectionListener(new SelectionAdapter() {
			@Override
			public void widgetSelected(SelectionEvent e) {
				FileDialog dialog = new FileDialog(getShell(), SWT.OPEN);
				dialog.setFilterExtensions(new String[] { "*.txt" });
				String selected = dialog.open();
				if (selected != null) {
					txtWhitelist.setText(selected);
				}
			}
		});

		btnDryRun = new Button(composite, SWT.CHECK);
		btnDryRun.setText(Messages.ConfigExportImport_DryRun);
		btnDryRun.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false, 3, 1));

		Composite buttons = new Composite(composite, SWT.NONE);
		buttons.setLayout(new GridLayout(2, false));
		buttons.setLayoutData(new GridData(SWT.FILL, SWT.TOP, true, false, 3, 1));
		Button btnExport = new Button(buttons, SWT.PUSH);
		btnExport.setText(Messages.ConfigExportImport_Export);
		btnExport.addSelectionListener(new SelectionAdapter() {
			@Override
			public void widgetSelected(SelectionEvent e) {
				doExport();
			}
		});
		Button btnImport = new Button(buttons, SWT.PUSH);
		btnImport.setText(Messages.ConfigExportImport_Import);
		btnImport.addSelectionListener(new SelectionAdapter() {
			@Override
			public void widgetSelected(SelectionEvent e) {
				doImport();
			}
		});

		updateEnablement();
		return composite;
	}

	private void loadUsers() {
		users = new ArrayList<>(CoreModelServiceHolder.get().getQuery(IUser.class).execute());
		users.sort(Comparator.comparing(IUser::getLabel));
		comboUsers.removeAll();
		for (IUser user : users) {
			IContact contact = user.getAssignedContact();
			String label = user.getLabel()
					+ (contact != null ? " (" + contact.getLabel() + ")" : StringUtils.EMPTY);
			comboUsers.add(label);
			comboUsers.setData(label, user);
		}
		// preselect the active user
		ContextServiceHolder.get().getActiveUserContact().ifPresent(activeContact -> {
			for (IUser user : users) {
				IContact contact = user.getAssignedContact();
				if (contact != null && contact.getId().equals(activeContact.getId())) {
					int idx = users.indexOf(user);
					if (idx >= 0 && idx < comboUsers.getItemCount()) {
						comboUsers.select(idx);
					}
					return;
				}
			}
		});
		if (comboUsers.getSelectionIndex() < 0 && comboUsers.getItemCount() > 0) {
			comboUsers.select(0);
		}
	}

	private void updateEnablement() {
		comboUsers.setEnabled(btnScopeUser.getSelection());
	}

	private boolean isGlobalScope() {
		return btnScopeGlobal != null && btnScopeGlobal.getSelection();
	}

	private IContact getSelectedUserContact() {
		if (comboUsers.getSelectionIndex() < 0) {
			return null;
		}
		IUser user = (IUser) comboUsers.getData(comboUsers.getItem(comboUsers.getSelectionIndex()));
		return user != null ? user.getAssignedContact() : null;
	}

	private List<String> loadWhitelist() throws IOException {
		String path = txtWhitelist.getText();
		if (StringUtils.isBlank(path)) {
			return null;
		}
		return ConfigJsonUtil.loadWhitelist(new File(path));
	}

	private Map<String, String> collectEntries() {
		Map<String, String> entries = new TreeMap<>();
		if (isGlobalScope()) {
			for (IConfig config : CoreModelServiceHolder.get().getQuery(IConfig.class).execute()) {
				entries.put(config.getKey(), config.getValue());
			}
		} else {
			IContact contact = getSelectedUserContact();
			if (contact == null) {
				return entries;
			}
			CoreModelServiceHolder.get().getQuery(IUserConfig.class)
					.and("ownerid", COMPARATOR.EQUALS, contact.getId()).execute()
					.forEach(uc -> entries.put(uc.getKey(), uc.getValue()));
		}
		return entries;
	}

	private Long getHighestLastUpdate() {
		if (isGlobalScope()) {
			return CoreModelServiceHolder.get().getHighestLastUpdate(IConfig.class);
		} else {
			return CoreModelServiceHolder.get().getHighestLastUpdate(IUserConfig.class);
		}
	}

	private boolean checkRight() {
		Class<?> aceClass = isGlobalScope() ? IConfig.class : IUserConfig.class;
		if (!AccessControlServiceHolder.get().evaluate(EvACE.of(aceClass, Right.UPDATE))) {
			MessageDialog.openError(getShell(), Messages.ConfigExportImport_Error,
					Messages.ConfigExportImport_NoRight);
			return false;
		}
		return true;
	}

	private void doExport() {
		if (!checkRight()) {
			return;
		}
		IContact userContact = isGlobalScope() ? null : getSelectedUserContact();
		if (!isGlobalScope() && userContact == null) {
			MessageDialog.openError(getShell(), Messages.ConfigExportImport_Error,
					Messages.ConfigExportImport_NoUser);
			return;
		}
		FileDialog dialog = new FileDialog(getShell(), SWT.SAVE);
		dialog.setFilterExtensions(new String[] { "*.json" });
		String selected = dialog.open();
		if (selected == null) {
			return;
		}
		try {
			Map<String, String> entries = collectEntries();
			List<String> whitelist = loadWhitelist();
			entries = ConfigJsonUtil.applyWhitelist(entries, whitelist);
			JsonObject root = ConfigJsonUtil.toJsonTree(entries, getHighestLastUpdate(),
					userContact != null ? userContact.getId() : null);
			ConfigJsonUtil.writeJsonToFile(root, new File(selected));
			MessageDialog.openInformation(getShell(), Messages.ConfigExportImport_Export,
					String.format(Messages.ConfigExportImport_ExportOk, selected, entries.size()));
		} catch (IOException | IllegalStateException e) {
			LOG.error("export failed", e);
			MessageDialog.openError(getShell(), Messages.ConfigExportImport_Error, e.getMessage());
		}
	}

	private void doImport() {
		if (!checkRight()) {
			return;
		}
		IContact userContact = isGlobalScope() ? null : getSelectedUserContact();
		if (!isGlobalScope() && userContact == null) {
			MessageDialog.openError(getShell(), Messages.ConfigExportImport_Error,
					Messages.ConfigExportImport_NoUser);
			return;
		}
		FileDialog dialog = new FileDialog(getShell(), SWT.OPEN);
		dialog.setFilterExtensions(new String[] { "*.json" });
		String selected = dialog.open();
		if (selected == null) {
			return;
		}
		try {
			Map<String, String> incoming = ConfigJsonUtil.flatten(ConfigJsonUtil.readJsonFromFile(new File(selected)));
			List<String> whitelist = loadWhitelist();
			incoming = ConfigJsonUtil.applyWhitelist(incoming, whitelist);
			Map<String, String> current = collectEntries();
			Map<String, String> changes = ConfigJsonUtil.diff(current, incoming);
			if (btnDryRun.getSelection()) {
				String text = changes.isEmpty() ? Messages.ConfigExportImport_NoChanges
						: String.join("\n", changes.entrySet().stream()
								.map(e -> e.getKey() + ": " + e.getValue()).toList());
				MessageDialog.openInformation(getShell(), Messages.ConfigExportImport_ChangesPreview, text);
				return;
			}
			if (changes.isEmpty()) {
				MessageDialog.openInformation(getShell(), Messages.ConfigExportImport_Import,
						Messages.ConfigExportImport_NoChanges);
				return;
			}
			if (!MessageDialog.openQuestion(getShell(), Messages.ConfigExportImport_Import,
					Messages.ConfigExportImport_ConfirmImport)) {
				return;
			}
			int applied = 0;
			for (Map.Entry<String, String> entry : incoming.entrySet()) {
				if (userContact != null) {
					ConfigServiceHolder.get().set(userContact, entry.getKey(), entry.getValue());
				} else {
					ConfigServiceHolder.get().set(entry.getKey(), entry.getValue());
				}
				applied++;
			}
			MessageDialog.openInformation(getShell(), Messages.ConfigExportImport_Import,
					String.format(Messages.ConfigExportImport_ImportOk, applied));
		} catch (IOException | IllegalStateException e) {
			LOG.error("import failed", e);
			MessageDialog.openError(getShell(), Messages.ConfigExportImport_Error, e.getMessage());
		}
	}

	@Override
	public boolean performOk() {
		return true;
	}
}

package com.github.mvysny.shepherd.web.ui

import com.github.mvysny.karibudsl.v10.KComposite
import com.github.mvysny.karibudsl.v10.KFormLayout
import com.github.mvysny.karibudsl.v10.VaadinDsl
import com.github.mvysny.karibudsl.v10.beanValidationBinder
import com.github.mvysny.karibudsl.v10.bigDecimalField
import com.github.mvysny.karibudsl.v10.bind
import com.github.mvysny.karibudsl.v10.button
import com.github.mvysny.karibudsl.v10.checkBox
import com.github.mvysny.karibudsl.v10.div
import com.github.mvysny.karibudsl.v10.emailField
import com.github.mvysny.karibudsl.v10.h3
import com.github.mvysny.karibudsl.v10.init
import com.github.mvysny.karibudsl.v10.integerField
import com.github.mvysny.karibudsl.v10.onClick
import com.github.mvysny.karibudsl.v10.span
import com.github.mvysny.karibudsl.v10.textField
import com.github.mvysny.karibudsl.v10.trimmingConverter
import com.github.mvysny.karibudsl.v10.verticalLayout
import com.github.mvysny.kaributools.navigateTo
import com.github.mvysny.shepherd.web.backend.DeployKey
import com.github.mvysny.shepherd.web.backend.GitRepo
import com.github.mvysny.shepherd.web.backend.ProjectId
import com.github.mvysny.shepherd.web.backend.ProjectRuntime
import com.github.mvysny.shepherd.web.backend.Projects
import com.github.mvysny.shepherd.web.GitUrlValidator
import com.github.mvysny.shepherd.web.ProjectIdValidator
import com.github.mvysny.shepherd.web.Services
import com.github.mvysny.shepherd.web.host
import com.github.mvysny.shepherd.web.validate
import com.github.mvysny.shepherd.web.security.checkProjectId
import com.github.mvysny.shepherd.web.security.getCurrentUser
import com.github.mvysny.shepherd.web.ui.components.DeployKeyPanel
import com.github.mvysny.shepherd.web.ui.components.Form
import com.github.mvysny.shepherd.web.ui.components.PageHeader
import com.github.mvysny.shepherd.web.ui.components.deployKeyPanel
import com.github.mvysny.shepherd.web.ui.components.StringContainsNoWhitespacesValidator
import com.github.mvysny.shepherd.web.ui.components.and
import com.github.mvysny.shepherd.web.ui.components.namedVarSetField
import com.github.mvysny.shepherd.web.ui.components.pageHeader
import com.github.mvysny.shepherd.web.ui.components.simpleStringSetField
import com.github.mvysny.shepherd.web.ui.components.validateNoWhitespaces
import com.vaadin.flow.component.HasComponents
import com.vaadin.flow.component.button.ButtonVariant
import com.vaadin.flow.component.checkbox.Checkbox
import com.vaadin.flow.component.textfield.TextField
import com.vaadin.flow.data.binder.Binder
import com.vaadin.flow.data.binder.Validator
import com.vaadin.flow.data.validator.EmailValidator
import com.vaadin.flow.function.SerializablePredicate
import com.vaadin.flow.router.BeforeEvent
import com.vaadin.flow.router.HasDynamicTitle
import com.vaadin.flow.router.HasUrlParameter
import com.vaadin.flow.router.Route
import jakarta.annotation.security.PermitAll

/** Edits a project; *Save & apply* applies it at once and goes back to the project's page. */
@Route("project/edit", layout = MainLayout::class)
@PermitAll
class EditProjectRoute : KComposite(), HasUrlParameter<String>, HasDynamicTitle {
    private lateinit var header: PageHeader
    private lateinit var form: ProjectForm
    private lateinit var project: MutableProject
    private val layout = ui {
        verticalLayout(padding = false) {
            addClassNames("page", "form-page")
            header = pageHeader()
            form = projectForm(false)
            div {
                addClassName("form-buttons")
                button("Cancel") {
                    addThemeVariants(ButtonVariant.TERTIARY)
                    onClick { navigateTo(ProjectOverviewRoute::class, project.id!!) }
                }
                button("Save & Apply") {
                    addThemeVariants(ButtonVariant.PRIMARY)
                    onClick { save() }
                }
            }
        }
    }

    override fun setParameter(event: BeforeEvent, parameter: String) {
        val project = checkProjectId(parameter)
        header.title = "Edit ${project.id.id}"
        this.project = project.toMutable()
        form.read(this.project)
    }

    override fun getPageTitle(): String = header.title

    private fun save() {
        if (!form.writeIfValid(project)) {
            return
        }

        val projects = Services.get().projects
        projects.update(project.toProject(projects))
        navigateTo(ProjectOverviewRoute::class, project.id!!)
    }
}

/**
 * Edits [MutableProject] in unbuffered mode. Unbuffered because of nested mutable sets. Each field has
 * a short label, and its helper text says what the guide's `docs/user/project-settings.md` says at
 * length.
 */
class ProjectForm(val creatingNew: Boolean) : KFormLayout(), Form<MutableProject> {
    override val binder: Binder<MutableProject> = beanValidationBinder()

    private val config = Services.get().config
    private val deployKeyPanel: DeployKeyPanel

    /**
     * The deploy key made when *private* was ticked, for [Projects.create]; null while
     * it's unticked. Made once per form, so the key the user already added on the forge survives an
     * untick and a tick again.
     */
    val deployKey: DeployKey? get() = if (deployKeyPanel.isVisible) madeKey else null
    private var madeKey: DeployKey? = null

    private fun showDeployKey(private: Boolean) {
        if (private && madeKey == null) {
            madeKey = Services.get().projects.generateDeployKey()
            deployKeyPanel.publicKey = madeKey!!.publicKey
        }
        deployKeyPanel.isVisible = private
    }

    /** Where the project runs on the main domain: `https://project-id.v-herd.app` until [id] is a valid one. */
    private fun mainUrlOf(id: String?): String =
        ProjectId(if (id != null && ProjectId.isValid(id)) id else "project-id").mainDomainURL(host)

    private val publishOnMainDomain: Checkbox
    private val branch: TextField
    private val gitRepoPrivate: Checkbox
    private val projectId: TextField
    private val description: TextField
    private val webPage: TextField

    /** The value [fillInFrom] last put in each field, which the next URL replaces. */
    private val filledIn = mutableMapOf<TextField, String>()

    /**
     * Fills in what the repository [url] tells: whether the repo is private, which an SSH URL alone
     * is ([GitRepo]); the project ID and the home page; and from GitHub the description and the
     * branch. A value the user typed stays, save the private tick.
     */
    private fun fillInFrom(url: String) {
        if (GitUrlValidator.validate(url).isError) return
        gitRepoPrivate.value = GitRepo.isSshUrl(url)
        val info = Services.get().repoLookup.lookup(url)
        fillIn(projectId, GitRepo.projectIdOf(url)?.id)
        fillIn(webPage, GitRepo.webPageOf(url))
        fillIn(description, info?.description?.takeIf { it.isNotBlank() })
        fillIn(branch, info?.defaultBranch)
    }

    private fun fillIn(field: TextField, value: String?) {
        if (field.value.isBlank() || field.value == filledIn[field]) {
            field.value = value.orEmpty()
            if (value == null) filledIn.remove(field) else filledIn[field] = value
        }
    }

    init {
        val isAdmin = getCurrentUser().isAdmin
        val maxMemory = config.maxProjectRuntimeResources.memoryMb
        val maxCpu = config.maxProjectRuntimeResources.cpu

        h3("Git repository") { colspan = 2 }
        textField("Repository URL") {
            setId("gitRepoURL")
            helperText = "The https:// URL you'd git clone, e.g. https://github.com/mvysny/vaadin-boot-example-gradle. " +
                    "A private repo takes its SSH URL instead, e.g. git@github.com:owner/repo.git. Can't be changed later."
            colspan = 2
            isEnabled = creatingNew // can't change git repo URL atm
            bind(binder)
                .trimmingConverter()
                .validateNoWhitespaces()
                .withValidator(GitUrlValidator)
                .bind(MutableProject::gitRepoURL)
            addValueChangeListener {
                deployKeyPanel.gitRepoUrl = it.value
                // not when the binder reads a project in
                if (it.isFromClient) fillInFrom(it.value.trim())
            }
        }
        branch = textField("Branch") {
            setId("gitRepoBranch")
            helperText = "Usually main or master. Each new commit on it is built within five minutes."
            bind(binder)
                .trimmingConverter()
                .validateNoWhitespaces()
                .bind(MutableProject::gitRepoBranch)
        }
        gitRepoPrivate = checkBox("Private repository") {
            setId("gitRepoPrivate")
            helperText = "Shepherd clones it with a deploy key of the project's own, which you add to the repo. Can't be changed later."
            isEnabled = creatingNew
            bind(binder).bind(MutableProject::gitRepoPrivate)
            if (creatingNew) {
                addValueChangeListener { showDeployKey(it.value) }
            }
        }
        deployKeyPanel = deployKeyPanel {
            colspan = 2
            isVisible = false
        }

        h3("Project") { colspan = 2 }
        projectId = textField("Project ID") {
            setId("projectid")
            if (creatingNew) {
                helperText = "The app runs at ${mainUrlOf(null)}. Lowercase letters, digits and '-'. Can't be changed later."
            }
            isEnabled = creatingNew // can't change project ID
            bind(binder)
                .trimmingConverter()
                .withValidator(ProjectIdValidator)
                .bind(MutableProject::id)
            addValueChangeListener { publishOnMainDomain.label = "Publish at ${mainUrlOf(it.value)}" }
        }
        description = textField("Description") {
            setId("description")
            helperText = "What the project is, in a line."
            bind(binder).trimmingConverter().bind(MutableProject::description)
        }
        webPage = textField("Home page") {
            setId("webpage")
            helperText = "Where to read about the project. Empty: its git repository."
            colspan = 2
            bind(binder).trimmingConverter().bind(MutableProject::webpage)
        }

        h3("People") { colspan = 2 }
        textField("Owner") {
            setId("projectOwnerName")
            helperText = "Only the Shepherd admin hands a project to someone else."
            isEnabled = isAdmin
            bind(binder).trimmingConverter().bind(MutableProject::projectOwnerName)
        }
        emailField("Owner's e-mail") {
            setId("projectOwnerEmail")
            helperText = "Failed builds are mailed here."
            isEnabled = isAdmin
            bind(binder).trimmingConverter().bind(MutableProject::projectOwnerEmail)
        }
        simpleStringSetField("Co-admins") {
            setId("additionalAdmins")
            val domain = config.ssoOnlyAllowEmailsEndingWith
            helperText = "E-mails of who else manages the project; they get the failed-build mails too." +
                    if (domain == null) "" else " Only $domain addresses, as only they sign in."
            hint = "name@vaadin.com"
            colspan = 2
            newValueValidator = EmailValidator("Must be a valid e-mail address")
                .and(Validator.from(SerializablePredicate<String?> { it == null || config.allowsEmail(it) }, "Must be a $domain address"))
            bind(binder).bind(MutableProject::projectAdmins)
            isRequiredIndicatorVisible = false // never null, often empty
        }

        h3("Build") { colspan = 2 }
        span("Every build gets ${config.buildResources}, for at most ${config.buildTimeoutMinutes} minutes.") {
            addClassName("form-note")
            colspan = 2
        }
        namedVarSetField("Build-time variables") {
            setId("buildEnv")
            helperText = "For what the repo must not commit, such as the Vaadin licence key VAADIN_OFFLINE_KEY: " +
                    "the build sees them, the app's image never holds them. What can be public goes in the repo's .env."
            colspan = 2
            bind(binder).bind(MutableProject::buildEnv)
            isRequiredIndicatorVisible = false // never null, often empty
        }

        h3("Runtime") { colspan = 2 }
        integerField("Memory (MB)") {
            setId("runtimeMemoryMb")
            helperText = "A hard limit, at most $maxMemory MB: past it the app is killed without a word in its log. " +
                    "Set -Xmx well below it, since Java takes 100 MB or more besides its heap: " +
                    "256 MB with -Xmx128m suits a small Vaadin demo, 400 MB with -Xmx200m a Spring Boot app."
            bind(binder)
                .withValidator(SerializablePredicate { it == null || it <= maxMemory }, "Can not be larger than $maxMemory")
                .bind(MutableProject::runtimeMemoryMb)
        }
        bigDecimalField("CPU cores") {
            setId("runtimeCpu")
            helperText = "At most $maxCpu; 1.0 is one core." + if (isAdmin) "" else " The admin sets it."
            isEnabled = isAdmin
            bind(binder)
                .withValidator(SerializablePredicate { it == null || it <= maxCpu.toBigDecimal() }, "Can not be larger than $maxCpu")
                .bind(MutableProject::runtimeCpu)
        }
        namedVarSetField("Runtime variables") {
            setId("envVars")
            helperText = "What the app sees when it runs, e.g. SPRING_PROFILES_ACTIVE. Shepherd sets PORT itself."
            colspan = 2
            bind(binder).bind(MutableProject::envVars)
            isRequiredIndicatorVisible = false // never null, often empty
        }
        checkBox("Keep ${ProjectRuntime.DATA_DIR} across builds") {
            setId("dataVolume")
            helperText = "What the app writes under ${ProjectRuntime.DATA_DIR} survives builds and restarts; point its data folder there. " +
                    "Clearing this deletes it at the app's next restart. Nothing is backed up."
            colspan = 2
            bind(binder).bind(MutableProject::dataVolume)
        }

        h3("Publishing") { colspan = 2 }
        publishOnMainDomain = checkBox("Publish at ${mainUrlOf(null)}") {
            setId("publishOnMainDomain")
            colspan = 2
            bind(binder).bind(MutableProject::publishOnMainDomain)
        }
        simpleStringSetField("Additional domains") {
            setId("publishAdditionalDomains")
            helperText = "E.g. yourproject.com, whose DNS points at $host first; never $host nor a subdomain of it."
            hint = "yourproject.com"
            colspan = 2
            newValueValidator = StringContainsNoWhitespacesValidator()
            bind(binder).bind(MutableProject::publishAdditionalDomains)
            isRequiredIndicatorVisible = false // never null, often empty
        }
        checkBox("HTTPS on additional domains") {
            setId("publishAdditionalDomainsHttps")
            helperText = "Each domain gets its Let's Encrypt certificate, and plain http redirects to https. " +
                    "Untick it where something in front, such as Cloudflare, terminates https. The main domain is always https."
            colspan = 2
            bind(binder).bind(MutableProject::publishAdditionalDomainsHttps)
        }
    }

    override fun additionalValidation(bean: MutableProject) {
        bean.validate()
        if (creatingNew) {
            if (Services.get().descriptors.existsProject(ProjectId(bean.id!!))) {
                throw RuntimeException("${bean.id}: project already exists")
            }
        }
    }
}

fun (@VaadinDsl HasComponents).projectForm(creatingNew: Boolean, block: ProjectForm.() -> Unit = {}) = init(ProjectForm(creatingNew), block)

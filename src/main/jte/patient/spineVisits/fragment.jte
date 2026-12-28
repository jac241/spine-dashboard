@import edu.jefferson.spine.web.presenter.OutpatientDashboardView
@import edu.jefferson.spine.web.PageContext

@param PageContext page
@param String displayName
@param OutpatientDashboardView dashboard = null
@param boolean loadError = false

@template.patient.components.statusBanner(
    page = page,
    displayName = displayName,
    statusBanner = dashboard != null ? dashboard.statusBanner() : null,
    loading = false,
    oob = true
)

@template.patient.spineVisits.list(
    page = page,
    dashboard = dashboard,
    loadError = loadError
)

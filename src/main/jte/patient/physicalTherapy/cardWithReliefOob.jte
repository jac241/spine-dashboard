@import edu.jefferson.spine.web.PageContext
@import edu.jefferson.spine.web.presenter.PhysicalTherapyReliefSummaryView
@import edu.jefferson.spine.web.presenter.PhysicalTherapySessionCardView

@param PageContext page
@param PhysicalTherapySessionCardView session
@param PhysicalTherapyReliefSummaryView latestRelief = null
@param String toastMessageKey = null

@template.patient.physicalTherapy.sessionCard(page = page, session = session)
@template.patient.physicalTherapy.overviewRelief(page = page, relief = latestRelief, oob = true)
@template.components.toastOob(page = page, messageKey = toastMessageKey)

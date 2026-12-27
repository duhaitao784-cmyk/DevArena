package com.devarena.incident;

import com.devarena.acceptance.AcceptanceReport.Slot;
import com.devarena.incident.IncidentCatalog.Action;
import com.devarena.incident.IncidentCatalog.Incident;

/** 调用者只能选择已登记的题目。执行参数来自本次校验过的目录，不能由 HTTP 请求覆盖。 */
interface IncidentExecutor {

    record Context(long projectId, Incident incident, int catalogRevision, IncidentReport.Baseline baseline, Slot slot) {
    }

    Action action();

    IncidentReport execute(Context context);
}

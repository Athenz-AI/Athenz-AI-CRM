package ai.athenz.crm.reports;

import ai.athenz.crm.tenancy.WorkspaceService;
import ai.athenz.crm.tenancy.WorkspaceService.Principal;
import java.time.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * The dashboard. Every number counts only records the caller can see. Dates follow the workspace time zone, and amounts
 * in different currencies are never added together. Open deals have no amount in this CRM, so they are counted.
 */
@Service
@Transactional
class ReportService {
    static final int STALE_DAYS=14;
    record StageTotal(String pipeline,String stage,long deals) {}
    record Revenue(String currency,String amount,long deals) {}
    record SourceTotal(String source,long leads,long converted) {}
    record StaleDeal(UUID id,String title,String stage,LocalDate lastActivity) {}
    record Dashboard(LocalDate from,LocalDate to,List<StageTotal> open,List<Revenue> won,long wonDeals,long lostDeals,List<SourceTotal> sources,
                     long overdueTasks,long staleDeals,List<StaleDeal> stale) {}
    private static final String LAST="""
        greatest(d.created_at,(select max(h.created_at) from deal_stage_history h where h.tenant_id=d.tenant_id and h.deal_id=d.id),
          (select max(a.occurred_at) from activities a where a.tenant_id=d.tenant_id and a.kind='deals' and a.record_id=d.id))
        """;
    private final JdbcClient db;
    private final WorkspaceService workspaces;
    ReportService(JdbcClient db,WorkspaceService workspaces) { this.db=db; this.workspaces=workspaces; }

    public Dashboard dashboard(Principal user,UUID tenant,int days) {
        if(!workspaces.scopeWorkspace(user,tenant,false).canAccessLeads()) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if(!Set.of(30,90,365).contains(days)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var to=workspaces.today(tenant);
        var from=to.minusDays(days-1);
        var zone=ZoneId.of(db.sql("select time_zone from workspaces where tenant_id=?").param(tenant).query(String.class).single());
        var start=from.atStartOfDay(zone).toOffsetDateTime();
        var end=to.plusDays(1).atStartOfDay(zone).toOffsetDateTime();
        var stale=Instant.now().minus(Duration.ofDays(STALE_DAYS)).atOffset(ZoneOffset.UTC);

        var open=db.sql("""
            select p.name as pipeline,s.name as stage,count(d.id) as deals from pipelines p
            join pipeline_stages s on s.tenant_id=p.tenant_id and s.pipeline_id=p.id and s.version=p.version and s.outcome='OPEN'
            left join deals d on d.tenant_id=p.tenant_id and d.pipeline_id=p.id and d.stage_id=s.id and d.archived_at is null
            where p.tenant_id=? group by p.id,p.name,s.position,s.name order by lower(p.name),p.id,s.position limit 100
            """).param(tenant).query(StageTotal.class).list();
        // Won deals count on their closing date, archived or not. Lost deals have no closing date, so the stage move counts.
        var won=db.sql("""
            select currency,trim_scale(sum(amount))::text as amount,count(*) as deals from deals
            where tenant_id=? and outcome='WON' and close_date between ? and ? group by currency order by currency
            """).param(tenant).param(from).param(to).query(Revenue.class).list();
        long lost=db.sql("""
            select count(*) from deals d where d.tenant_id=? and d.outcome='LOST' and
              (select max(h.created_at) from deal_stage_history h where h.tenant_id=d.tenant_id and h.deal_id=d.id and h.outcome='LOST')>=? and
              (select max(h.created_at) from deal_stage_history h where h.tenant_id=d.tenant_id and h.deal_id=d.id and h.outcome='LOST')<?
            """).param(tenant).param(start).param(end).query(Long.class).single();
        var sources=db.sql("""
            select l.source,count(*) as leads,count(c.lead_id) as converted from leads l
            left join lead_conversions c on c.tenant_id=l.tenant_id and c.lead_id=l.id
            where l.tenant_id=? and l.merged_at is null and l.created_at>=? and l.created_at<? group by l.source order by leads desc,l.source
            """).param(tenant).param(start).param(end).query(SourceTotal.class).list();
        long overdue=db.sql("select count(*) from tasks where tenant_id=? and status='OPEN' and due_date<?").param(tenant).param(to).query(Long.class).single();
        String quiet=" from (select d.id,d.title,d.tenant_id,d.pipeline_id,d.stage_id,"+LAST+" as last from deals d where d.tenant_id=? and d.outcome='OPEN' and d.archived_at is null) d where d.last<?";
        long staleCount=db.sql("select count(*)"+quiet).param(tenant).param(stale).query(Long.class).single();
        var deals=db.sql("select d.id,d.title,(select s.name from pipeline_stages s join pipelines p on p.tenant_id=s.tenant_id and p.id=s.pipeline_id and p.version=s.version "+
                "where s.tenant_id=d.tenant_id and s.pipeline_id=d.pipeline_id and s.id=d.stage_id) as stage,(d.last at time zone '"+zone.getId()+"')::date as last_activity"+quiet+" order by d.last,d.id limit 10")
            .param(tenant).param(stale).query(StaleDeal.class).list();
        return new Dashboard(from,to,open,won,won.stream().mapToLong(Revenue::deals).sum(),lost,sources,overdue,staleCount,deals);
    }
}

package org.cloudbus.cloudsim.web.loadbalancer;

import org.cloudbus.cloudsim.EX.disk.HddVm;
import org.cloudbus.cloudsim.web.BaseWebLoadBalancer;
import org.cloudbus.cloudsim.web.IDBBalancer;
import org.cloudbus.cloudsim.web.WebSession;
import org.cloudbus.cloudsim.EX.util.CustomLog;

import java.util.*;
import java.util.logging.Level;

/**
 * Simple Load Balancer - Distributes sessions to least loaded VMs
 * 
 * Algorithm: Round-Robin with CPU utilization awareness
 * - Tracks CPU and RAM utilization of each VM
 * - Assigns sessions to VMs with lowest combined utilization
 * - Suitable for quick deployment and understanding
 */
public class SimpleLoadBalancerImpl extends BaseWebLoadBalancer {

    public SimpleLoadBalancerImpl(long appId, String ip, List<HddVm> appServers, IDBBalancer dbBalancer) {
        super(appId, ip, appServers, dbBalancer);
    }

    @Override
    public void assignToServers(final WebSession... sessions) {
        List<WebSession> unassignedSessions = new ArrayList<>();
        
        // Filter sessions that need assignment
        for (WebSession session : sessions) {
            if (session.getAppVmId() == null) {
                unassignedSessions.add(session);
            }
        }
        
        if (unassignedSessions.isEmpty()) {
            return;
        }

        List<HddVm> runningVMs = getRunningAppServers();
        
        if (runningVMs.isEmpty()) {
            logError(unassignedSessions);
            return;
        }

        // Assign each session to the least loaded VM
        for (WebSession session : unassignedSessions) {
            HddVm selectedVm = selectLeastLoadedVm(runningVMs);
            if (selectedVm != null) {
                session.setAppVmId(selectedVm.getId());
                CustomLog.printf("[Simple LB] Session %d → VM %s (CPU: %.1f%%, RAM: %.1f%%)",
                               session.getSessionId(), selectedVm.getName(),
                               selectedVm.getCPUUtil() * 100, selectedVm.getRAMUtil() * 100);
            }
        }

        // Set DB balancer
        for (WebSession session : sessions) {
            if (session.getDbBalancer() == null) {
                session.setDbBalancer(getDbBalancer());
            }
        }
    }

    /**
     * Selects the VM with lowest combined CPU+RAM utilization
     */
    private HddVm selectLeastLoadedVm(List<HddVm> vms) {
        HddVm selected = null;
        double minLoad = Double.MAX_VALUE;

        for (HddVm vm : vms) {
            if (vm.isOutOfMemory()) {
                continue;
            }
            
            double load = vm.getCPUUtil() + vm.getRAMUtil();
            if (load < minLoad) {
                minLoad = load;
                selected = vm;
            }
        }

        return selected;
    }

    private void logError(List<WebSession> sessions) {
        for (WebSession session : sessions) {
            if (getAppServers().isEmpty()) {
                CustomLog.printf(Level.SEVERE, 
                    "[Simple LB] Session %d failed (no servers)", session.getSessionId());
            } else {
                CustomLog.printf(Level.SEVERE,
                    "[Simple LB] Session %d failed (all servers offline)", session.getSessionId());
            }
        }
    }
}

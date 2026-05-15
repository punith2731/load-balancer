package org.cloudbus.cloudsim.examples.webui;

import org.cloudbus.cloudsim.Cloudlet;
import org.cloudbus.cloudsim.Datacenter;
import org.cloudbus.cloudsim.DatacenterCharacteristics;
import org.cloudbus.cloudsim.Host;
import org.cloudbus.cloudsim.Pe;
import org.cloudbus.cloudsim.Storage;
import org.cloudbus.cloudsim.Vm;
import org.cloudbus.cloudsim.VmAllocationPolicySimple;
import org.cloudbus.cloudsim.VmSchedulerTimeShared;
import org.cloudbus.cloudsim.core.CloudSim;
import org.cloudbus.cloudsim.EX.DatacenterBrokerEX;
import org.cloudbus.cloudsim.EX.disk.DataItem;
import org.cloudbus.cloudsim.EX.disk.HddCloudletSchedulerTimeShared;
import org.cloudbus.cloudsim.EX.disk.HddDataCenter;
import org.cloudbus.cloudsim.EX.disk.HddHost;
import org.cloudbus.cloudsim.EX.disk.HddPe;
import org.cloudbus.cloudsim.EX.disk.HddVm;
import org.cloudbus.cloudsim.EX.disk.VmDiskScheduler;
import org.cloudbus.cloudsim.EX.util.CustomLog;
import org.cloudbus.cloudsim.EX.util.TextUtil;
import org.cloudbus.cloudsim.provisioners.BwProvisionerSimple;
import org.cloudbus.cloudsim.provisioners.PeProvisionerSimple;
import org.cloudbus.cloudsim.provisioners.RamProvisionerSimple;
import org.cloudbus.cloudsim.web.CompositeGenerator;
import org.cloudbus.cloudsim.web.ILoadBalancer;
import org.cloudbus.cloudsim.web.IGenerator;
import org.cloudbus.cloudsim.web.SimpleDBBalancer;
import org.cloudbus.cloudsim.web.SimpleWebLoadBalancer;
import org.cloudbus.cloudsim.web.StatGenerator;
import org.cloudbus.cloudsim.web.WebCloudlet;
import org.cloudbus.cloudsim.web.WebSession;
import org.cloudbus.cloudsim.web.workload.brokers.WebBroker;
import org.uncommons.maths.number.ConstantGenerator;
import org.uncommons.maths.number.NumberGenerator;
import org.uncommons.maths.random.GaussianGenerator;
import org.uncommons.maths.random.MersenneTwisterRNG;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Random;

/**
 * Runs the CloudSim web example and returns a browser-friendly summary.
 */
public final class CloudSimWebSimulationService {

    private static final DataItem DATA = new DataItem(5);
    private static final int MAX_SESSION_COUNT = 1_000;
    private static final int SAMPLE_CLOUDLET_LINES = 25;

    public synchronized SimulationResult run(final int sessionCount) {
        final int safeSessionCount = Math.max(1, Math.min(sessionCount, MAX_SESSION_COUNT));
        final long start = System.currentTimeMillis();

        configureLogger();

        try {
            CloudSim.init(1, Calendar.getInstance(), false);

            final Datacenter datacenter = createDatacenter("WebDataCenter");
            final WebBroker broker = new WebBroker("Broker", 5, 10_000, datacenter.getId());

            final List<Vm> vmList = new ArrayList<>();
            final int mips = 250;
            final int ioMips = 200;
            final long size = 10_000;
            final int ram = 512;
            final long bw = 1_000;
            final int pesNumber = 1;
            final String vmm = "Xen";

            final HddVm appServerVM = new HddVm("App-Srv", broker.getId(), mips, ioMips, pesNumber, ram, bw, size,
                    vmm, new HddCloudletSchedulerTimeShared(), new Integer[0]);
            final HddVm dbServerVM = new HddVm("Db-Srv", broker.getId(), mips, ioMips, pesNumber, ram, bw, size,
                    vmm, new HddCloudletSchedulerTimeShared(), new Integer[0]);

            final ILoadBalancer balancer = new SimpleWebLoadBalancer(1, "127.0.0.1", Arrays.asList(appServerVM),
                    new SimpleDBBalancer(dbServerVM));
            broker.addLoadBalancer(balancer);

            vmList.add(appServerVM);
            vmList.add(dbServerVM);
            broker.submitGuestList(vmList);

            final List<WebSession> sessions = generateRandomSessions(broker, safeSessionCount);
            broker.submitSessionsAtTime(sessions, balancer.getAppId(), 1);

            CloudSim.startSimulation();

            final List<Cloudlet> cloudlets = broker.getCloudletReceivedList();
            CloudSim.stopSimulation();

            final long elapsedMs = System.currentTimeMillis() - start;
            final List<String> summaryLines = buildSummaryLines(safeSessionCount, cloudlets, broker, elapsedMs);
            return new SimulationResult(safeSessionCount, elapsedMs, cloudlets.size(), broker.getCanceledSessions().size(),
                    summaryLines);
        } catch (Exception e) {
            e.printStackTrace();
            throw new IllegalStateException("The CloudSim simulation failed to run.", e);
        }
    }

    private void configureLogger() {
        final Properties props = new Properties();
        final Path configFile = Paths.get("custom_log.properties");

        if (Files.exists(configFile)) {
            try (InputStream is = Files.newInputStream(configFile)) {
                props.load(is);
            } catch (IOException e) {
                throw new IllegalStateException("Unable to read custom_log.properties.", e);
            }
        }

        try {
            CustomLog.configLogger(props);
        } catch (IOException e) {
            throw new IllegalStateException("Unable to configure CloudSim logging.", e);
        }
    }

    private List<WebSession> generateRandomSessions(final DatacenterBrokerEX broker, final int sessionNum) {
        final Random rng = new MersenneTwisterRNG();
        final GaussianGenerator cpuGen = new GaussianGenerator(1000, 20, rng);
        final GaussianGenerator ramGen = new GaussianGenerator(5, 1, rng);
        final GaussianGenerator ioGen = new GaussianGenerator(1000, 20, rng);
        final NumberGenerator<Integer> modifiesDataGen = new ConstantGenerator<>(0);

        final Map<String, NumberGenerator<? extends Number>> generators = new HashMap<>();
        generators.put(StatGenerator.CLOUDLET_LENGTH, cpuGen);
        generators.put(StatGenerator.CLOUDLET_RAM, ramGen);
        generators.put(StatGenerator.CLOUDLET_IO, ioGen);
        generators.put(StatGenerator.CLOUDLET_MODIFIES_DATA, modifiesDataGen);

        final IGenerator<WebCloudlet> appServerGenerator = new StatGenerator(generators, DATA);
        final IGenerator<Collection<WebCloudlet>> dbServerGenerator = new CompositeGenerator<>(new StatGenerator(
                generators, DATA));

        final List<WebSession> sessions = new ArrayList<>();
        for (int i = 0; i < sessionNum; i++) {
            sessions.add(new WebSession(appServerGenerator, dbServerGenerator, broker.getId(), -1, 100));
        }
        return sessions;
    }

    private Datacenter createDatacenter(final String name) {
        final List<Host> hostList = new ArrayList<>();
        final List<Pe> peList = new ArrayList<>();
        final List<HddPe> hddList = new ArrayList<>();

        final int mips = 1000;
        final int iops = 1000;
        peList.add(new Pe(0, new PeProvisionerSimple(mips)));
        hddList.add(new HddPe(new PeProvisionerSimple(iops), DATA));

        final int ram = 2048;
        final long storage = 1_000_000;
        final int bw = 10_000;

        hostList.add(new HddHost(new RamProvisionerSimple(ram), new BwProvisionerSimple(bw), storage, peList, hddList,
                new VmSchedulerTimeShared(peList), new VmDiskScheduler(hddList)));

        final String arch = "x86";
        final String os = "Linux";
        final String vmm = "Xen";
        final double timeZone = 10.0;
        final double cost = 3.0;
        final double costPerMem = 0.05;
        final double costPerStorage = 0.001;
        final double costPerBw = 0.0;
        final LinkedList<Storage> storageList = new LinkedList<>();

        final DatacenterCharacteristics characteristics = new DatacenterCharacteristics(arch, os, vmm, hostList,
                timeZone, cost, costPerMem, costPerStorage, costPerBw);

        try {
            return new HddDataCenter(name, characteristics, new VmAllocationPolicySimple(hostList), storageList, 0);
        } catch (Exception e) {
            throw new IllegalStateException("Unable to create the CloudSim datacenter.", e);
        }
    }

    private List<String> buildSummaryLines(final int sessionCount, final List<Cloudlet> cloudlets,
            final WebBroker broker, final long elapsedMs) {
        final List<String> lines = new ArrayList<>();
        lines.add(String.format(Locale.US, "Requested sessions: %d", sessionCount));
        lines.add(String.format(Locale.US, "Cloudlets received: %d", cloudlets.size()));
        lines.add(String.format(Locale.US, "Canceled sessions: %d", broker.getCanceledSessions().size()));
        lines.add(String.format(Locale.US, "Completed and active sessions: %d", broker.getServedSessions().size()));
        lines.add(String.format(Locale.US, "Elapsed time: %d ms", elapsedMs));
        lines.add("");
        lines.add("Cloudlet sample:");
        lines.add(TextUtil.getCaptionLine(WebCloudlet.class));

        final int limit = Math.min(SAMPLE_CLOUDLET_LINES, cloudlets.size());
        for (int i = 0; i < limit; i++) {
            lines.add(TextUtil.getTxtLine(cloudlets.get(i)).trim());
        }

        if (cloudlets.size() > limit) {
            lines.add(String.format(Locale.US, "... %d more cloudlets omitted for brevity.", cloudlets.size() - limit));
        }

        return lines;
    }

    public record SimulationResult(int sessionCount, long elapsedMs, int cloudletsReceived, int canceledSessions,
            List<String> summaryLines) {
        public SimulationResult {
            summaryLines = List.copyOf(summaryLines);
        }

        public String toJson() {
            final StringBuilder json = new StringBuilder();
            json.append('{');
            json.append("\"sessionCount\":").append(sessionCount).append(',');
            json.append("\"elapsedMs\":").append(elapsedMs).append(',');
            json.append("\"cloudletsReceived\":").append(cloudletsReceived).append(',');
            json.append("\"canceledSessions\":").append(canceledSessions).append(',');
            json.append("\"summaryLines\":[");
            for (int i = 0; i < summaryLines.size(); i++) {
                if (i > 0) {
                    json.append(',');
                }
                json.append('"').append(jsonEscape(summaryLines.get(i))).append('"');
            }
            json.append(']');
            json.append('}');
            return json.toString();
        }
    }

    private static String jsonEscape(final String value) {
        final StringBuilder escaped = new StringBuilder();
        for (char c : value.toCharArray()) {
            switch (c) {
                case '\\' -> escaped.append("\\\\");
                case '"' -> escaped.append("\\\"");
                case '\b' -> escaped.append("\\b");
                case '\f' -> escaped.append("\\f");
                case '\n' -> escaped.append("\\n");
                case '\r' -> escaped.append("\\r");
                case '\t' -> escaped.append("\\t");
                default -> {
                    if (c < 0x20) {
                        escaped.append(String.format(Locale.US, "\\u%04x", (int) c));
                    } else {
                        escaped.append(c);
                    }
                }
            }
        }
        return escaped.toString();
    }
}

package org.cloudbus.cloudsim.examples.web.simple;

import org.cloudbus.cloudsim.*;
import org.cloudbus.cloudsim.core.CloudSim;
import org.cloudbus.cloudsim.EX.disk.*;
import org.cloudbus.cloudsim.EX.util.CustomLog;
import org.cloudbus.cloudsim.provisioners.BwProvisionerSimple;
import org.cloudbus.cloudsim.provisioners.PeProvisionerSimple;
import org.cloudbus.cloudsim.provisioners.RamProvisionerSimple;
import org.cloudbus.cloudsim.web.*;
import org.cloudbus.cloudsim.web.loadbalancer.SimpleLoadBalancerImpl;
import org.cloudbus.cloudsim.web.workload.brokers.WebBroker;
import org.uncommons.maths.number.ConstantGenerator;
import org.uncommons.maths.number.NumberGenerator;
import org.uncommons.maths.random.GaussianGenerator;
import org.uncommons.maths.random.MersenneTwisterRNG;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.*;

/**
 * Simple CloudSim Load Balancer Example
 * 
 * Demonstrates a simple least-loaded VM selection load balancer.
 * Based on CloudSimWebExample with custom SimpleLoadBalancerImpl.
 */
public class SimpleLoadBalancerExample {

    static DataItem data = new DataItem(5);

    public static void main(String[] args) throws SecurityException, IOException {
        System.out.println("\n===================================");
        System.out.println("Simple CloudSim Load Balancer");
        System.out.println("===================================\n");

        // Configure logging
        Properties props = new Properties();
        try (InputStream is = Files.newInputStream(Paths.get("custom_log.properties"))) {
            props.load(is);
        }
        CustomLog.configLogger(props);

        try {
            // Initialize CloudSim
            int numBrokers = 1;
            boolean trace_flag = false;
            CloudSim.init(numBrokers, Calendar.getInstance(), trace_flag);
            System.out.println("✓ CloudSim initialized");

            // Create Datacenter
            Datacenter datacenter0 = createDatacenter("WebDataCenter");
            System.out.println("✓ Datacenter created");

            // Create Broker
            WebBroker broker = new WebBroker("Broker", 5, 10000, datacenter0.getId());
            System.out.println("✓ Web Broker created");

            // Create VMs
            List<Vm> vmlist = new ArrayList<>();

            int mips = 250;
            int ioMips = 200;
            long size = 10000;
            int ram = 512;
            long bw = 1000;
            int pesNumber = 1;
            String vmm = "Xen";

            // App Server VM
            HddVm vm1 = new HddVm("AppServer", broker.getId(), mips, ioMips, pesNumber, ram, bw, size, vmm,
                                  new HddCloudletSchedulerTimeShared(), new Integer[0]);

            // Database VM
            HddVm vm2 = new HddVm("DatabaseServer", broker.getId(), mips, ioMips, pesNumber, ram, bw, size, vmm,
                                  new HddCloudletSchedulerTimeShared(), new Integer[0]);

            vmlist.add(vm1);
            vmlist.add(vm2);

            broker.submitGuestList(vmlist);
            System.out.println("✓ 2 VMs created");

            // Create and add Load Balancer
            List<HddVm> appServers = new ArrayList<>();
            appServers.add(vm1);
            
            IDBBalancer dbBalancer = new SimpleDBBalancer(vm2);
            ILoadBalancer loadBalancer = new SimpleLoadBalancerImpl(1, "127.0.0.1", appServers, dbBalancer);
            broker.addLoadBalancer(loadBalancer);
            System.out.println("✓ Simple Load Balancer configured\n");

            // Generate and submit sessions
            List<WebSession> sessions = generateSessions(broker, 10);
            broker.submitSessionsAtTime(sessions, loadBalancer.getAppId(), 1);
            System.out.println("✓ 10 Web sessions submitted\n");

            // Run Simulation
            System.out.println("Running simulation...\n");
            CloudSim.startSimulation();
            List<Cloudlet> newList = broker.getCloudletReceivedList();
            CloudSim.stopSimulation();

            // Print Results
            System.out.println("\n===================================");
            System.out.println("SIMULATION COMPLETE");
            System.out.println("===================================");
            System.out.println("Cloudlets Processed: " + newList.size());
            System.out.println("Sessions Submitted: " + sessions.size());
            System.out.println("✓ Success!\n");

        } catch (Exception e) {
            System.err.println("✗ Error: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * Creates a datacenter with HDD storage support
     */
    private static Datacenter createDatacenter(String name) {
        List<Host> hostList = new ArrayList<>();
        List<Pe> peList = new ArrayList<>();
        List<HddPe> hddList = new ArrayList<>();

        int mips = 1000;
        int iops = 1000;

        peList.add(new Pe(0, new PeProvisionerSimple(mips)));
        hddList.add(new HddPe(new PeProvisionerSimple(iops), data));

        int ram = 2048;
        long storage = 1000000;
        int bw = 10000;

        hostList.add(new HddHost(new RamProvisionerSimple(ram), new BwProvisionerSimple(bw), storage, peList, hddList,
                new VmSchedulerTimeShared(peList), new VmDiskScheduler(hddList)));

        String arch = "x86";
        String os = "Linux";
        String vmm = "Xen";
        double time_zone = 10.0;
        double cost = 3.0;
        double costPerMem = 0.05;
        double costPerStorage = 0.001;
        double costPerBw = 0.0;
        LinkedList<Storage> storageList = new LinkedList<>();

        DatacenterCharacteristics characteristics = new DatacenterCharacteristics(arch, os, vmm, hostList, time_zone,
                cost, costPerMem, costPerStorage, costPerBw);

        Datacenter datacenter = null;
        try {
            datacenter = new HddDataCenter(name, characteristics, new VmAllocationPolicySimple(hostList), storageList,
                    0);
        } catch (Exception e) {
            e.printStackTrace();
        }

        return datacenter;
    }

    /**
     * Generates web sessions with CloudSim generators
     */
    private static List<WebSession> generateSessions(WebBroker broker, int sessionNum) {
        Random rng = new MersenneTwisterRNG();
        GaussianGenerator cpuGen = new GaussianGenerator(100, 20, rng);
        GaussianGenerator ramGen = new GaussianGenerator(5, 1, rng);
        GaussianGenerator ioGen = new GaussianGenerator(1000, 20, rng);
        NumberGenerator<Integer> modifiesDataGen = new ConstantGenerator<>(0);

        Map<String, NumberGenerator<? extends Number>> generators = new HashMap<>();
        generators.put(StatGenerator.CLOUDLET_LENGTH, cpuGen);
        generators.put(StatGenerator.CLOUDLET_RAM, ramGen);
        generators.put(StatGenerator.CLOUDLET_IO, ioGen);
        generators.put(StatGenerator.CLOUDLET_MODIFIES_DATA, modifiesDataGen);
        IGenerator<WebCloudlet> asGenerator = new StatGenerator(generators, data);
        IGenerator<Collection<WebCloudlet>> dbGenerator = new CompositeGenerator<>(new StatGenerator(
                generators, data));

        List<WebSession> sessions = new ArrayList<>();
        for (int i = 0; i < sessionNum; i++) {
            WebSession session = new WebSession(asGenerator, dbGenerator, broker.getId(), -1, 100);
            sessions.add(session);
        }
        return sessions;
    }
}


package com.exchange.api_gateway.auction2;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "auction2")
public class Auction2Properties {

    private long seed = 4242L;
    private double initialPrice = 45000.00;
    private double tickSize = 0.01;

    private int snapshotHz = 15;
    private int microAuctionIntervalMs = 25;

    // Order flow rates (per second)
    private double makerRatePerSec = 20.0;
    private double cancelRatePerSec = 12.0;

    // Taker Hawkes-like parameters
    private double takerBaseBuyPerSec = 6.0;
    private double takerBaseSellPerSec = 6.0;
    private double[] hawkesTausSec = new double[] { 0.05, 0.5, 5.0 };
    private double[] hawkesAlphas = new double[] { 0.15, 0.10, 0.06 }; // must sum < 1 per side across events

    // Maker quoting and size
    private double makerDistanceShape = 2.0; // higher -> more near-touch concentration
    private double sizeLognormalMu = -1.0;
    private double sizeLognormalSigma = 0.8;
    private double maxOrderSize = 5.0;

    // Regime model
    private int regimeStepMs = 500;
    private double regimeTheta = 0.08; // mean reversion speed
    private double regimeSigma = 0.6;  // volatility of drift state
    private double trendBiasRange = 0.25; // fraction adjustment to taker base imbalance

    // Intent queues
    private int uiQueueCapacity = 2000;
    private int simQueueCapacity = 20000;

    // Seeding configuration
    private int seedLevels = 120;
    private double seedBaseQty = 8.0;
    private double seedDecay = 0.985;
    private double seedMinQty = 0.25;

    public long getSeed() { return seed; }
    public void setSeed(long seed) { this.seed = seed; }

    public double getInitialPrice() { return initialPrice; }
    public void setInitialPrice(double initialPrice) { this.initialPrice = initialPrice; }

    public double getTickSize() { return tickSize; }
    public void setTickSize(double tickSize) { this.tickSize = tickSize; }

    public int getSnapshotHz() { return snapshotHz; }
    public void setSnapshotHz(int snapshotHz) { this.snapshotHz = snapshotHz; }

    public int getMicroAuctionIntervalMs() { return microAuctionIntervalMs; }
    public void setMicroAuctionIntervalMs(int microAuctionIntervalMs) { this.microAuctionIntervalMs = microAuctionIntervalMs; }

    public double getMakerRatePerSec() { return makerRatePerSec; }
    public void setMakerRatePerSec(double makerRatePerSec) { this.makerRatePerSec = makerRatePerSec; }

    public double getCancelRatePerSec() { return cancelRatePerSec; }
    public void setCancelRatePerSec(double cancelRatePerSec) { this.cancelRatePerSec = cancelRatePerSec; }

    public double getTakerBaseBuyPerSec() { return takerBaseBuyPerSec; }
    public void setTakerBaseBuyPerSec(double takerBaseBuyPerSec) { this.takerBaseBuyPerSec = takerBaseBuyPerSec; }

    public double getTakerBaseSellPerSec() { return takerBaseSellPerSec; }
    public void setTakerBaseSellPerSec(double takerBaseSellPerSec) { this.takerBaseSellPerSec = takerBaseSellPerSec; }

    public double[] getHawkesTausSec() { return hawkesTausSec; }
    public void setHawkesTausSec(double[] hawkesTausSec) { this.hawkesTausSec = hawkesTausSec; }

    public double[] getHawkesAlphas() { return hawkesAlphas; }
    public void setHawkesAlphas(double[] hawkesAlphas) { this.hawkesAlphas = hawkesAlphas; }

    public double getMakerDistanceShape() { return makerDistanceShape; }
    public void setMakerDistanceShape(double makerDistanceShape) { this.makerDistanceShape = makerDistanceShape; }

    public double getSizeLognormalMu() { return sizeLognormalMu; }
    public void setSizeLognormalMu(double sizeLognormalMu) { this.sizeLognormalMu = sizeLognormalMu; }

    public double getSizeLognormalSigma() { return sizeLognormalSigma; }
    public void setSizeLognormalSigma(double sizeLognormalSigma) { this.sizeLognormalSigma = sizeLognormalSigma; }

    public double getMaxOrderSize() { return maxOrderSize; }
    public void setMaxOrderSize(double maxOrderSize) { this.maxOrderSize = maxOrderSize; }

    public int getRegimeStepMs() { return regimeStepMs; }
    public void setRegimeStepMs(int regimeStepMs) { this.regimeStepMs = regimeStepMs; }

    public double getRegimeTheta() { return regimeTheta; }
    public void setRegimeTheta(double regimeTheta) { this.regimeTheta = regimeTheta; }

    public double getRegimeSigma() { return regimeSigma; }
    public void setRegimeSigma(double regimeSigma) { this.regimeSigma = regimeSigma; }

    public double getTrendBiasRange() { return trendBiasRange; }
    public void setTrendBiasRange(double trendBiasRange) { this.trendBiasRange = trendBiasRange; }

    public int getUiQueueCapacity() { return uiQueueCapacity; }
    public void setUiQueueCapacity(int uiQueueCapacity) { this.uiQueueCapacity = uiQueueCapacity; }

    public int getSimQueueCapacity() { return simQueueCapacity; }
    public void setSimQueueCapacity(int simQueueCapacity) { this.simQueueCapacity = simQueueCapacity; }

    public int getSeedLevels() { return seedLevels; }
    public void setSeedLevels(int seedLevels) { this.seedLevels = seedLevels; }

    public double getSeedBaseQty() { return seedBaseQty; }
    public void setSeedBaseQty(double seedBaseQty) { this.seedBaseQty = seedBaseQty; }

    public double getSeedDecay() { return seedDecay; }
    public void setSeedDecay(double seedDecay) { this.seedDecay = seedDecay; }

    public double getSeedMinQty() { return seedMinQty; }
    public void setSeedMinQty(double seedMinQty) { this.seedMinQty = seedMinQty; }
}



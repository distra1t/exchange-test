package com.exchange.api_gateway.auction2;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Random;
import java.util.concurrent.BlockingQueue;

class OrderFlowModel {

	private final Auction2Properties props;
	private final Random rng;
	private final BlockingQueue<OrderIntent> simQueue;
	private final RegimeModel regime;

	// Hawkes state per side and per scale
	private final double[] intensityBuy;
	private final double[] intensitySell;

	OrderFlowModel(Auction2Properties props, Random rng, BlockingQueue<OrderIntent> uiQueue,
			BlockingQueue<OrderIntent> simQueue, RegimeModel regime) {
		this.props = props;
		this.rng = rng;
		this.simQueue = simQueue;
		this.regime = regime;
		int n = props.getHawkesTausSec().length;
		this.intensityBuy = new double[n];
		this.intensitySell = new double[n];
		for (int i = 0; i < n; i++) {
			intensityBuy[i] = props.getTakerBaseBuyPerSec() / n;
			intensitySell[i] = props.getTakerBaseSellPerSec() / n;
		}
	}

	void tickMakers(BigDecimal mid, BigDecimal tick) {
		// Sample a maker arrival using rate props.getMakerRatePerSec()
		// We approximate via Bernoulli per tick step using dt from auction interval
		double dt = props.getMicroAuctionIntervalMs() / 1000.0;
		double p = 1.0 - Math.exp(-props.getMakerRatePerSec() * dt);
		if (rng.nextDouble() < p) {
			// Skew maker side slightly against current bias to add resiliency
			double bias = regime.takerImbalanceBias();
			double buyProb = 0.5 - 0.15 * Math.signum(bias);
			boolean buy = rng.nextDouble() < Math.max(0.1, Math.min(0.9, buyProb));
			BigDecimal price = sampleMakerPrice(mid, tick, buy);
			BigDecimal size = sampleSize();
			enqueueSim(new OrderIntent(OrderIntent.Type.MAKER, buy ? OrderIntent.Side.BUY : OrderIntent.Side.SELL, price, size, OrderIntent.Source.SIM));
		}
	}

	void tickCancels(BigDecimal mid, BigDecimal bestBid, BigDecimal bestAsk) {
		double dt = props.getMicroAuctionIntervalMs() / 1000.0;
		double p = 1.0 - Math.exp(-props.getCancelRatePerSec() * dt);
		if (rng.nextDouble() < p) {
			boolean buy = rng.nextBoolean();
			BigDecimal ref = buy ? bestBid : bestAsk;
			if (ref != null) {
				BigDecimal size = sampleSize();
				enqueueSim(new OrderIntent(OrderIntent.Type.CANCEL, buy ? OrderIntent.Side.BUY : OrderIntent.Side.SELL, ref, size, OrderIntent.Source.SIM));
			}
		}
	}

	void tickTakers() {
		// Update intensities toward base and add self-excitation based on recent events (simplified)
		double dt = props.getMicroAuctionIntervalMs() / 1000.0;
		double[] taus = props.getHawkesTausSec();
		double[] alphas = props.getHawkesAlphas();
		// Decay
		for (int i = 0; i < taus.length; i++) {
			double decay = Math.exp(-dt / Math.max(1e-9, taus[i]));
			intensityBuy[i] = intensityBuy[i] * decay + (1 - decay) * (props.getTakerBaseBuyPerSec() / taus.length);
			intensitySell[i] = intensitySell[i] * decay + (1 - decay) * (props.getTakerBaseSellPerSec() / taus.length);
		}
		// Apply bias from regime
		double bias = regime.takerImbalanceBias();
		for (int i = 0; i < taus.length; i++) {
			intensityBuy[i] *= (1.0 + Math.max(0, bias));
			intensitySell[i] *= (1.0 + Math.max(0, -bias));
		}
		// Aggregate total rate per side
		double lambdaBuy = 0.0, lambdaSell = 0.0;
		for (int i = 0; i < taus.length; i++) { lambdaBuy += intensityBuy[i]; lambdaSell += intensitySell[i]; }
		double pBuy = 1.0 - Math.exp(-lambdaBuy * dt);
		double pSell = 1.0 - Math.exp(-lambdaSell * dt);
		if (rng.nextDouble() < pBuy) {
			enqueueSim(new OrderIntent(OrderIntent.Type.TAKER, OrderIntent.Side.BUY, null, sampleSize(), OrderIntent.Source.SIM));
			selfExcite(true, alphas);
		}
		if (rng.nextDouble() < pSell) {
			enqueueSim(new OrderIntent(OrderIntent.Type.TAKER, OrderIntent.Side.SELL, null, sampleSize(), OrderIntent.Source.SIM));
			selfExcite(false, alphas);
		}
	}

	private void selfExcite(boolean buy, double[] alphas) {
		for (int i = 0; i < alphas.length; i++) {
			if (buy) intensityBuy[i] += alphas[i]; else intensitySell[i] += alphas[i];
		}
	}

	private BigDecimal sampleMakerPrice(BigDecimal mid, BigDecimal tick, boolean buy) {
		// Distance in ticks: quadratic near-touch concentration
		int maxTicks = 20;
		double u = rng.nextDouble();
		int d = Math.max(1, (int)Math.round(Math.pow(u, props.getMakerDistanceShape()) * maxTicks));
		BigDecimal offset = tick.multiply(BigDecimal.valueOf(d));
		BigDecimal px = buy ? mid.subtract(offset) : mid.add(offset);
		return px.setScale(2, RoundingMode.HALF_UP);
	}

	private BigDecimal sampleSize() {
		double z = rng.nextGaussian();
		double v = Math.exp(props.getSizeLognormalMu() + props.getSizeLognormalSigma() * z);
		v = Math.min(v, props.getMaxOrderSize());
		return BigDecimal.valueOf(v).setScale(4, RoundingMode.HALF_UP);
	}

	private void enqueueSim(OrderIntent intent) {
		// Best-effort non-blocking to preserve latency
		simQueue.offer(intent);
	}
}



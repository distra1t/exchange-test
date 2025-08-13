package com.exchange.api_gateway.auction2;

import java.util.Random;

class RegimeModel {

	private final Auction2Properties props;
	private final Random rng;

	// Latent drift state influencing taker imbalance and maker widths
	private double drift; // in ticks per second notionally

	RegimeModel(Auction2Properties props, Random rng) {
		this.props = props;
		this.rng = rng;
		this.drift = 0.0;
	}

	void step() {
		double dt = props.getRegimeStepMs() / 1000.0;
		drift += props.getRegimeTheta() * (0.0 - drift) * dt + props.getRegimeSigma() * Math.sqrt(dt) * rng.nextGaussian();
	}

	// Signed bias in [-trendBiasRange, +trendBiasRange]
	double takerImbalanceBias() {
		double range = props.getTrendBiasRange();
		double x = Math.max(-range, Math.min(range, drift));
		return x;
	}
}



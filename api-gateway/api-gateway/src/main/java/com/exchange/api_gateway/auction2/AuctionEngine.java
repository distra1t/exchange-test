package com.exchange.api_gateway.auction2;

import com.exchange.api_gateway.model.OrderBookSnapshot;
import com.exchange.api_gateway.model.Trade;
import com.exchange.api_gateway.service.MarketDataHandler;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledFuture;

@Profile("auction2")
@Service
public class AuctionEngine {

	private final Auction2Properties props;
	private final MarketDataHandler marketDataHandler;

	// Single-writer book owned by auction thread
	private final NavigableMap<BigDecimal, BigDecimal> bids = new TreeMap<>(Collections.reverseOrder());
	private final NavigableMap<BigDecimal, BigDecimal> asks = new TreeMap<>();

	// Intent queues: UI has priority, SIM is background
	private final BlockingQueue<OrderIntent> uiQueue;
	private final BlockingQueue<OrderIntent> simQueue;

	// Scheduler and RNG
	private ThreadPoolTaskScheduler scheduler;
	private ScheduledFuture<?> auctionFuture;
	private ScheduledFuture<?> snapshotFuture;
	private ScheduledFuture<?> regimeFuture;
	private ScheduledFuture<?> advancedFuture;

	private Random rng;
	private BigDecimal tick;
	private BigDecimal mid;
	private BigDecimal lastTrade;

	// Models
	private RegimeModel regime;
	private OrderFlowModel flow;

	// Advanced order state
	private final List<StopOrder> stopOrders = Collections.synchronizedList(new ArrayList<>());
	private final List<TwapOrder> twapOrders = Collections.synchronizedList(new ArrayList<>());

	private record StopOrder(OrderIntent.Side side, BigDecimal stopPrice, boolean market, BigDecimal limitPrice, BigDecimal quantity) {}
	private static class TwapOrder {
		final OrderIntent.Side side;
		final boolean market;
		final BigDecimal price; // only for limit
		final BigDecimal totalQuantity;
		final int slices;
		final Instant start;
		final Duration duration;
		int emitted;

		TwapOrder(OrderIntent.Side side, boolean market, BigDecimal price, BigDecimal totalQuantity, int slices, Instant start, Duration duration) {
			this.side = side;
			this.market = market;
			this.price = price;
			this.totalQuantity = totalQuantity;
			this.slices = slices;
			this.start = start;
			this.duration = duration;
			this.emitted = 0;
		}
	}

	public AuctionEngine(Auction2Properties props, MarketDataHandler marketDataHandler) {
		this.props = props;
		this.marketDataHandler = marketDataHandler;
		this.uiQueue = new LinkedBlockingQueue<>(props.getUiQueueCapacity());
		this.simQueue = new LinkedBlockingQueue<>(props.getSimQueueCapacity());
	}

	@PostConstruct
	public void start() {
		this.rng = new Random(props.getSeed());
		this.tick = BigDecimal.valueOf(props.getTickSize()).setScale(2, RoundingMode.HALF_UP);
		this.mid = BigDecimal.valueOf(props.getInitialPrice()).setScale(2, RoundingMode.HALF_UP);
		this.lastTrade = mid;

		seedBook();

		scheduler = new ThreadPoolTaskScheduler();
		scheduler.setPoolSize(1); // single-threaded to own book and avoid CME
		scheduler.setThreadNamePrefix("auction2-");
		scheduler.initialize();

		this.regime = new RegimeModel(props, rng);
		this.flow = new OrderFlowModel(props, rng, uiQueue, simQueue, regime);

		auctionFuture = scheduler.scheduleAtFixedRate(this::auctionTick, Duration.ofMillis(props.getMicroAuctionIntervalMs()));
		snapshotFuture = scheduler.scheduleAtFixedRate(this::broadcastSnapshot, Duration.ofMillis(Math.max(50, 1000L / Math.max(1, props.getSnapshotHz()))));
		regimeFuture = scheduler.scheduleAtFixedRate(regime::step, Duration.ofMillis(props.getRegimeStepMs()));
		advancedFuture = scheduler.scheduleAtFixedRate(this::processAdvancedOrders, Duration.ofMillis(props.getMicroAuctionIntervalMs()));
	}

	private void seedBook() {
		// Populate initial symmetric depth around mid with decaying sizes
		int levels = Math.max(20, props.getSeedLevels());
		double base = Math.max(0.1, props.getSeedBaseQty());
		double decay = Math.min(0.999, Math.max(0.90, props.getSeedDecay()));
		double minQty = Math.max(0.01, props.getSeedMinQty());
		double q = base;
		for (int i = 1; i <= levels; i++) {
			BigDecimal pxBid = mid.subtract(tick.multiply(BigDecimal.valueOf(i)));
			BigDecimal pxAsk = mid.add(tick.multiply(BigDecimal.valueOf(i)));
			BigDecimal qty = BigDecimal.valueOf(Math.max(minQty, q)).setScale(4, RoundingMode.HALF_UP);
			bids.put(pxBid, qty);
			asks.put(pxAsk, qty);
			q *= decay;
		}
	}

	@PreDestroy
	public void stop() {
		if (auctionFuture != null) auctionFuture.cancel(true);
		if (snapshotFuture != null) snapshotFuture.cancel(true);
		if (regimeFuture != null) regimeFuture.cancel(true);
		if (advancedFuture != null) advancedFuture.cancel(true);
		if (scheduler != null) scheduler.shutdown();
	}

	// Public API for controller
	public void submitOrder(String type, String side, BigDecimal price, BigDecimal quantity,
						 BigDecimal stopPrice, BigDecimal limitPrice, Integer twapDurationSec, Integer twapSlices) {
		OrderIntent.Side s = side.equalsIgnoreCase("BUY") ? OrderIntent.Side.BUY : OrderIntent.Side.SELL;
		String upper = type == null ? "LIMIT" : type.toUpperCase();
		switch (upper) {
			case "MARKET" -> {
				uiQueue.offer(new OrderIntent(OrderIntent.Type.TAKER, s, null, quantity, OrderIntent.Source.UI));
			}
			case "LIMIT" -> {
				BigDecimal px = price == null ? mid : price.setScale(2, RoundingMode.HALF_UP);
				uiQueue.offer(new OrderIntent(OrderIntent.Type.MAKER, s, px, quantity, OrderIntent.Source.UI));
			}
			case "STOP_MARKET" -> {
				BigDecimal sp = stopPrice.setScale(2, RoundingMode.HALF_UP);
				stopOrders.add(new StopOrder(s, sp, true, null, quantity));
			}
			case "STOP_LIMIT" -> {
				BigDecimal sp = stopPrice.setScale(2, RoundingMode.HALF_UP);
				BigDecimal lp = limitPrice.setScale(2, RoundingMode.HALF_UP);
				stopOrders.add(new StopOrder(s, sp, false, lp, quantity));
			}
			case "TWAP_MARKET" -> {
				int slices = Math.max(1, twapSlices);
				Duration dur = Duration.ofSeconds(Math.max(1, twapDurationSec));
				TwapOrder tw = new TwapOrder(s, true, null, quantity, slices, Instant.now(), dur);
				twapOrders.add(tw);
			}
			case "TWAP_LIMIT" -> {
				int slices = Math.max(1, twapSlices);
				Duration dur = Duration.ofSeconds(Math.max(1, twapDurationSec));
				BigDecimal px = price == null ? mid : price.setScale(2, RoundingMode.HALF_UP);
				TwapOrder tw = new TwapOrder(s, false, px, quantity, slices, Instant.now(), dur);
				twapOrders.add(tw);
			}
			default -> {
				// fallback to limit
				BigDecimal px = price == null ? mid : price.setScale(2, RoundingMode.HALF_UP);
				uiQueue.offer(new OrderIntent(OrderIntent.Type.MAKER, s, px, quantity, OrderIntent.Source.UI));
			}
		}
	}

	private void auctionTick() {
		// Generate background flow
		flow.tickTakers();
		BigDecimal bestBid = bids.isEmpty() ? mid.subtract(tick) : bids.firstKey();
		BigDecimal bestAsk = asks.isEmpty() ? mid.add(tick) : asks.firstKey();
		flow.tickMakers(mid, tick);
		flow.tickCancels(mid, bestBid, bestAsk);

		List<OrderIntent> batch = new ArrayList<>();
		uiQueue.drainTo(batch, 2000);
		simQueue.drainTo(batch, 5000);
		if (batch.isEmpty()) return;

		// Build combined demand/supply
		NavigableMap<BigDecimal, BigDecimal> demand = new TreeMap<>(Collections.reverseOrder());
		NavigableMap<BigDecimal, BigDecimal> supply = new TreeMap<>();
		for (var e : bids.entrySet()) demand.merge(e.getKey(), e.getValue(), BigDecimal::add);
		for (var e : asks.entrySet()) supply.merge(e.getKey(), e.getValue(), BigDecimal::add);

		BigDecimal takerBuy = BigDecimal.ZERO;
		BigDecimal takerSell = BigDecimal.ZERO;
		for (OrderIntent in : batch) {
			if (in.type() == OrderIntent.Type.MAKER) {
				if (in.side() == OrderIntent.Side.BUY) demand.merge(in.price(), in.quantity(), BigDecimal::add);
				else supply.merge(in.price(), in.quantity(), BigDecimal::add);
			} else if (in.type() == OrderIntent.Type.TAKER) {
				if (in.side() == OrderIntent.Side.BUY) takerBuy = takerBuy.add(in.quantity());
				else takerSell = takerSell.add(in.quantity());
			} else if (in.type() == OrderIntent.Type.CANCEL) {
				NavigableMap<BigDecimal, BigDecimal> side = (in.side() == OrderIntent.Side.BUY) ? demand : supply;
				side.merge(in.price(), in.quantity().negate(), BigDecimal::add);
			}
		}

		Set<BigDecimal> candidates = new HashSet<>();
		// Limit candidate set to near-touch window to prevent unrealistic jumps
		collectTopLevels(candidates, demand, 50, true);
		collectTopLevels(candidates, supply, 50, false);
		// Always include lastTrade to stabilize when only takers cross
		candidates.add(lastTrade);
		if (candidates.isEmpty()) {
			applyResiduals(batch);
			return;
		}

		BigDecimal bestP = lastTrade;
		BigDecimal bestVol = BigDecimal.ZERO;
		for (BigDecimal p : candidates) {
			BigDecimal buyCum = cumulativeAtOrAbove(demand, p).add(takerBuy);
			BigDecimal sellCum = cumulativeAtOrBelow(supply, p).add(takerSell);
			BigDecimal crossed = buyCum.min(sellCum);
			if (crossed.compareTo(bestVol) > 0 || (crossed.compareTo(bestVol) == 0 && tieBreak(p, bestP))) {
				bestVol = crossed; bestP = p;
			}
		}

		if (bestVol.compareTo(BigDecimal.ZERO) > 0) {
			consumeBidsAtOrAbove(bestP, bestVol);
			consumeAsksAtOrBelow(bestP, bestVol);
			applyResiduals(batch);
			String side = bestP.compareTo(lastTrade) >= 0 ? "BUY" : "SELL";
			lastTrade = bestP.setScale(2, RoundingMode.HALF_UP);
			mid = lastTrade; // pull mid toward trade for simplicity; regime affects flow not hard mid here
			marketDataHandler.broadcast(Map.of("type", "trade", "data", new Trade(side, lastTrade, bestVol, Instant.now())));
		} else {
			applyResiduals(batch);
		}

	}

	private void processAdvancedOrders() {
		processStopOrders();
		processTwapOrders();
	}

	private void processStopOrders() {
		if (stopOrders.isEmpty()) return;
		List<StopOrder> toTrigger = new ArrayList<>();
		synchronized (stopOrders) {
			Iterator<StopOrder> it = stopOrders.iterator();
			while (it.hasNext()) {
				StopOrder so = it.next();
				boolean trigger = (so.side == OrderIntent.Side.BUY) ? lastTrade.compareTo(so.stopPrice) >= 0 : lastTrade.compareTo(so.stopPrice) <= 0;
				if (trigger) {
					toTrigger.add(so);
					it.remove();
				}
			}
		}
		for (StopOrder so : toTrigger) {
			if (so.market) {
				uiQueue.offer(new OrderIntent(OrderIntent.Type.TAKER, so.side, null, so.quantity, OrderIntent.Source.UI));
			} else {
				uiQueue.offer(new OrderIntent(OrderIntent.Type.MAKER, so.side, so.limitPrice, so.quantity, OrderIntent.Source.UI));
			}
		}
	}

	private void processTwapOrders() {
		if (twapOrders.isEmpty()) return;
		Instant now = Instant.now();
		synchronized (twapOrders) {
			Iterator<TwapOrder> it = twapOrders.iterator();
			while (it.hasNext()) {
				TwapOrder tw = it.next();
				long slicesDue = slicesDue(now, tw);
				if (slicesDue <= 0) continue;
				BigDecimal perSlice = tw.totalQuantity.divide(BigDecimal.valueOf(tw.slices), 4, RoundingMode.HALF_UP);
				for (int i = 0; i < slicesDue; i++) {
					if (tw.market) {
						uiQueue.offer(new OrderIntent(OrderIntent.Type.TAKER, tw.side, null, perSlice, OrderIntent.Source.UI));
					} else {
						uiQueue.offer(new OrderIntent(OrderIntent.Type.MAKER, tw.side, tw.price, perSlice, OrderIntent.Source.UI));
					}
					tw.emitted++;
				}
				if (tw.emitted >= tw.slices) it.remove();
			}
		}
	}

	private long slicesDue(Instant now, TwapOrder tw) {
		long totalMs = tw.duration.toMillis();
		long stepMs = Math.max(1, totalMs / Math.max(1, tw.slices));
		long elapsedMs = Math.max(0, now.toEpochMilli() - tw.start.toEpochMilli());
		long shouldHave = Math.min(tw.slices, (elapsedMs / stepMs) + 1); // +1 to fire first slice immediately
		return Math.max(0, shouldHave - tw.emitted);
	}

	private boolean tieBreak(BigDecimal p, BigDecimal incumbent) {
		BigDecimal d1 = p.subtract(lastTrade).abs();
		BigDecimal d2 = incumbent.subtract(lastTrade).abs();
		int cmp = d1.compareTo(d2);
		if (cmp != 0) return cmp < 0;
		BigDecimal dMid1 = p.subtract(mid).abs();
		BigDecimal dMid2 = incumbent.subtract(mid).abs();
		return dMid1.compareTo(dMid2) < 0;
	}

	private BigDecimal cumulativeAtOrAbove(NavigableMap<BigDecimal, BigDecimal> side, BigDecimal price) {
		BigDecimal sum = BigDecimal.ZERO;
		for (var e : side.entrySet()) {
			if (e.getKey().compareTo(price) >= 0) sum = sum.add(e.getValue().max(BigDecimal.ZERO));
		}
		return sum.max(BigDecimal.ZERO);
	}

	private BigDecimal cumulativeAtOrBelow(NavigableMap<BigDecimal, BigDecimal> side, BigDecimal price) {
		BigDecimal sum = BigDecimal.ZERO;
		for (var e : side.entrySet()) {
			if (e.getKey().compareTo(price) <= 0) sum = sum.add(e.getValue().max(BigDecimal.ZERO));
		}
		return sum.max(BigDecimal.ZERO);
	}

	private void consumeBidsAtOrAbove(BigDecimal price, BigDecimal toFill) {
		Iterator<Map.Entry<BigDecimal, BigDecimal>> it = bids.entrySet().iterator();
		while (it.hasNext() && toFill.compareTo(BigDecimal.ZERO) > 0) {
			Map.Entry<BigDecimal, BigDecimal> e = it.next();
			if (e.getKey().compareTo(price) >= 0) {
				BigDecimal available = e.getValue();
				if (available.compareTo(BigDecimal.ZERO) > 0) {
					BigDecimal take = available.min(toFill);
					e.setValue(available.subtract(take));
					if (e.getValue().compareTo(BigDecimal.ZERO) <= 0) it.remove();
					toFill = toFill.subtract(take);
				}
			}
		}
	}

	private void consumeAsksAtOrBelow(BigDecimal price, BigDecimal toFill) {
		Iterator<Map.Entry<BigDecimal, BigDecimal>> it = asks.entrySet().iterator();
		while (it.hasNext() && toFill.compareTo(BigDecimal.ZERO) > 0) {
			Map.Entry<BigDecimal, BigDecimal> e = it.next();
			if (e.getKey().compareTo(price) <= 0) {
				BigDecimal available = e.getValue();
				if (available.compareTo(BigDecimal.ZERO) > 0) {
					BigDecimal take = available.min(toFill);
					e.setValue(available.subtract(take));
					if (e.getValue().compareTo(BigDecimal.ZERO) <= 0) it.remove();
					toFill = toFill.subtract(take);
				}
			}
		}
	}

	private void applyResiduals(List<OrderIntent> batch) {
		for (OrderIntent in : batch) {
			if (in.type() == OrderIntent.Type.MAKER) {
				updateLevel(in.side() == OrderIntent.Side.BUY ? bids : asks, in.price(), in.quantity());
			} else if (in.type() == OrderIntent.Type.CANCEL) {
				updateLevel(in.side() == OrderIntent.Side.BUY ? bids : asks, in.price(), in.quantity().negate());
			}
		}
		pruneEmpty(bids); pruneEmpty(asks);
	}

	private void pruneEmpty(NavigableMap<BigDecimal, BigDecimal> side) {
		side.entrySet().removeIf(e -> e.getValue().compareTo(BigDecimal.ZERO) <= 0);
	}

	private void updateLevel(NavigableMap<BigDecimal, BigDecimal> bookSide, BigDecimal price, BigDecimal quantity) {
		bookSide.merge(price, quantity, BigDecimal::add);
		if (bookSide.get(price).compareTo(BigDecimal.ZERO) <= 0) bookSide.remove(price);
	}

	private void collectTopLevels(Set<BigDecimal> out, NavigableMap<BigDecimal, BigDecimal> side, int limit, boolean isBidSide) {
		int i = 0;
		for (var e : side.entrySet()) {
			out.add(e.getKey());
			if (++i >= limit) break;
		}
	}

	private void broadcastSnapshot() {
		List<OrderBookSnapshot.Level> bidLevels = new ArrayList<>(15);
		int i = 0;
		for (var e : bids.entrySet()) {
			bidLevels.add(new OrderBookSnapshot.Level(e.getKey(), e.getValue()));
			if (++i >= 15) break;
		}
		List<OrderBookSnapshot.Level> askLevels = new ArrayList<>(15);
		i = 0;
		for (var e : asks.entrySet()) {
			askLevels.add(new OrderBookSnapshot.Level(e.getKey(), e.getValue()));
			if (++i >= 15) break;
		}
		marketDataHandler.broadcast(Map.of("type", "orderbook", "data", new OrderBookSnapshot(bidLevels, askLevels)));
	}
}



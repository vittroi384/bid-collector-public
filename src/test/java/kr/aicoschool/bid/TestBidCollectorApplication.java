package kr.aicoschool.bid;

import org.springframework.boot.SpringApplication;

public class TestBidCollectorApplication {

	public static void main(String[] args) {
		SpringApplication.from(BidCollectorApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}

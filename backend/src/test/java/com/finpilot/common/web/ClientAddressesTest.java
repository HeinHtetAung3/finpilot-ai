package com.finpilot.common.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class ClientAddressesTest {

    private static MockHttpServletRequest request(String... forwardedFor) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("10.0.0.7"); // the hosting proxy
        for (String header : forwardedFor) {
            request.addHeader(ClientAddresses.FORWARDED_FOR, header);
        }
        return request;
    }

    @Test
    void locallyTheSocketAddressIsTheVisitorAndTheHeaderIsIgnored() {
        ClientAddresses local = new ClientAddresses("remote-address", 1);

        assertThat(local.of(request("203.0.113.9"))).isEqualTo("10.0.0.7");
    }

    @Test
    void behindOneProxyTheEntryItAppendedCounts() {
        ClientAddresses render = new ClientAddresses("forwarded-for", 1);

        assertThat(render.of(request("198.51.100.20"))).isEqualTo("198.51.100.20");
    }

    @Test
    void whatAVisitorWritesIntoTheHeaderIsIgnored() {
        ClientAddresses render = new ClientAddresses("forwarded-for", 1);

        // The visitor sent "X-Forwarded-For: 1.2.3.4, 5.6.7.8"; the proxy appended the real address.
        assertThat(render.of(request("1.2.3.4, 5.6.7.8, 198.51.100.20"))).isEqualTo("198.51.100.20");
        assertThat(render.of(request("1.2.3.4", "198.51.100.20"))).isEqualTo("198.51.100.20");
    }

    @Test
    void behindTwoProxiesTheFirstProxysEntryCounts() {
        ClientAddresses twoHops = new ClientAddresses("forwarded-for", 2);

        assertThat(twoHops.of(request("1.2.3.4, 198.51.100.20, 172.16.0.3"))).isEqualTo("198.51.100.20");
    }

    @Test
    void withoutEnoughEntriesItFallsBackToTheSocketAddress() {
        ClientAddresses twoHops = new ClientAddresses("forwarded-for", 2);

        assertThat(twoHops.of(request("198.51.100.20"))).isEqualTo("10.0.0.7");
        assertThat(twoHops.of(request())).isEqualTo("10.0.0.7");
        assertThat(twoHops.of(request(" , "))).isEqualTo("10.0.0.7");
    }

    @Test
    void refusesAMisconfiguration() {
        assertThatThrownBy(() -> new ClientAddresses("x-real-ip", 1)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new ClientAddresses("forwarded-for", 0)).isInstanceOf(IllegalStateException.class);
    }
}

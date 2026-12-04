/*
 * Copyright 2026 Viscosiety B.V.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.viscosiety.contrib.tester.model;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.context.FhirVersionEnum;
import ca.uhn.fhir.parser.IParser;
import ca.uhn.fhir.rest.api.EncodingEnum;
import ca.uhn.fhir.rest.api.SummaryEnum;
import ca.uhn.fhir.rest.client.api.IClientInterceptor;
import ca.uhn.fhir.rest.client.api.IHttpRequest;
import ca.uhn.fhir.rest.client.api.IHttpResponse;
import ca.uhn.fhir.rest.client.api.ServerValidationModeEnum;
import ca.uhn.fhir.rest.client.impl.GenericClient;
import ca.uhn.fhir.rest.client.interceptor.BasicAuthInterceptor;
import ca.uhn.fhir.rest.server.IncomingRequestAddressStrategy;
import ca.uhn.fhir.rest.server.util.ITestingUiClientFactory;
import com.viscosiety.contrib.tester.Controller;
import com.viscosiety.contrib.tester.TesterConfig;
import jakarta.annotation.Nullable;
import jakarta.servlet.http.HttpServletRequest;
import org.apache.commons.lang3.Validate;
import org.springframework.web.bind.annotation.ModelAttribute;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.apache.commons.lang3.StringUtils.defaultString;
import static org.apache.commons.lang3.StringUtils.isBlank;
import static org.apache.commons.lang3.StringUtils.isNotBlank;

public class HomeRequest {

	private static final List<CachedClient> CLIENT_CACHE = Collections.synchronizedList(new ArrayList<>());

	private static class CachedClient {
		final GenericClient client;
		final long created;

		CachedClient(GenericClient client) {
			this.client = client;
			this.created = System.currentTimeMillis();
		}

		boolean isExpired() {
			return System.currentTimeMillis() - created > 60_000;
		}
	}

	private void purgeExpiredClients() {
		CLIENT_CACHE.removeIf(CachedClient::isExpired);
	}


	private String myEncoding;
	private String myPretty;
	private String myResource;
	private String myServerId;
	private String mySummary;
	private String myUsername;
	private String myPassword;


	@ModelAttribute("encoding")
	public String getEncoding() {
		return myEncoding;
	}

	@ModelAttribute("encoding")
	public String getPretty() {
		return myPretty;
	}

	@ModelAttribute("_summary")
	public String get_summary() {
		return mySummary;
	}

	@ModelAttribute("resource")
	public String getResource() {
		return myResource;
	}

	public String getServerBase(HttpServletRequest theRequest, TesterConfig theConfig) {
		String retVal;
		if (isBlank(myServerId) && !theConfig.getIdToServerBase().containsKey(myServerId)) {
			retVal = theConfig.getIdToServerBase().entrySet().iterator().next().getValue();
		} else {
			retVal = theConfig.getIdToServerBase().get(myServerId);
		}

		Validate.notNull(retVal, "No definition for server: %s", myServerId);

		if (retVal.contains("${serverBase}")) {
			IncomingRequestAddressStrategy strategy = new IncomingRequestAddressStrategy();
			strategy.setServletPath("");
			String base = strategy.determineServerBase(theRequest.getServletContext(), theRequest);
			if (base.endsWith("/")) {
				base = base.substring(0, base.length() - 1);
			}
			if (base.endsWith("/resource")) {
				base = base.substring(0, base.length() - "/resource".length());
			}
			retVal = retVal.replace("${serverBase}", base);
		}

		return retVal;
	}

	@ModelAttribute("serverId")
	public String getServerId() {
		return myServerId;
	}

	public String getServerIdWithDefault(TesterConfig theConfig) {
		String retVal = myServerId;
		if (isBlank(retVal)) {
			retVal = theConfig.getIdToServerBase().keySet().iterator().next();
		}
		return retVal;
	}

	public FhirVersionEnum getFhirVersion(TesterConfig theConfig) {
		if (isBlank(myServerId) && !theConfig.getIdToFhirVersion().containsKey(myServerId)) {
			return theConfig.getIdToFhirVersion().entrySet().iterator().next().getValue();
		} else {
			return theConfig.getIdToFhirVersion().get(myServerId);
		}
	}

	public String getServerName(TesterConfig theConfig) {
		if (isBlank(myServerId) && !theConfig.getIdToServerName().containsKey(myServerId)) {
			return theConfig.getIdToServerName().entrySet().iterator().next().getValue();
		} else {
			return theConfig.getIdToServerName().get(myServerId);
		}
	}

	public void setEncoding(String theEncoding) {
		myEncoding = theEncoding;
	}

	public void setPretty(String thePretty) {
		myPretty = thePretty;
	}

	public void set_summary(String theSummary) {
		mySummary = theSummary;
	}

	public void setResource(String theResource) {
		myResource = theResource;
	}

	public void setServerId(String theServerId) {
		myServerId = theServerId;
	}

	public String getUsername() {
		return myUsername;
	}

	public void setUsername(String theUsername) {
		myUsername = theUsername;
	}

	public String getPassword() {
		return myPassword;
	}

	public void setPassword(String thePassword) {
		myPassword = thePassword;
	}

	public GenericClient newClient(
			HttpServletRequest theRequest,
			FhirContext theContext,
			TesterConfig theConfig,
			@Nullable Controller.CaptureInterceptor theInterceptor) {
		theContext.getRestfulClientFactory().setServerValidationMode(ServerValidationModeEnum.NEVER);
		theContext.getRestfulClientFactory().setConnectTimeout(60 * 1000);
		theContext.getRestfulClientFactory().setConnectionRequestTimeout(60 * 1000);
		theContext.getRestfulClientFactory().setSocketTimeout(60 * 1000);

		GenericClient retVal;
		ITestingUiClientFactory clientFactory = theConfig.getClientFactory();
		if (clientFactory != null) {
			retVal = (GenericClient)
					clientFactory.newClient(theContext, theRequest, getServerBase(theRequest, theConfig));
		} else {
			retVal = (GenericClient) theContext.newRestfulGenericClient(getServerBase(theRequest, theConfig));
		}

		purgeExpiredClients();
		CLIENT_CACHE.add(new CachedClient(retVal));

		if (isNotBlank(myUsername) && isNotBlank(myPassword)) {
			retVal.registerInterceptor(new BasicAuthInterceptor(myUsername, myPassword));
		}

		retVal.registerInterceptor(new BufferResponseInterceptor());

		retVal.setKeepResponses(true);

		if ("true".equals(getPretty())) {
			retVal.setPrettyPrint(true);
		} else if ("false".equals(getPretty())) {
			retVal.setPrettyPrint(false);
		}

		if ("xml".equals(getEncoding())) {
			retVal.setEncoding(EncodingEnum.XML);
		} else if ("json".equals(getEncoding())) {
			retVal.setEncoding(EncodingEnum.JSON);
		}

		if (isNotBlank(get_summary())) {
			SummaryEnum summary = SummaryEnum.fromCode(get_summary());
			if (summary != null) {
				retVal.setSummary(summary);
			}
		}

		if (theInterceptor != null) {
			retVal.registerInterceptor(theInterceptor);
		}

		final String remoteAddr = org.slf4j.MDC.get("req.remoteAddr");
		retVal.registerInterceptor(new IClientInterceptor() {

			@Override
			public void interceptResponse(IHttpResponse theRequest) {
				// nothing
			}

			@Override
			public void interceptRequest(IHttpRequest theRequest) {
				if (isNotBlank(remoteAddr)) {
					theRequest.addHeader("x-forwarded-for", remoteAddr);
				}
			}
		});

		return retVal;
	}

	public IParser newParser(FhirContext theCtx) {
		if ("json".equals(getEncoding())) {
			return theCtx.newJsonParser();
		}
		return theCtx.newXmlParser();
	}

	public String getApiKey(HttpServletRequest theServletRequest, TesterConfig theConfig) {
		Boolean allowsApiKey;
		if (isBlank(myServerId) && !theConfig.getIdToFhirVersion().containsKey(myServerId)) {
			allowsApiKey =
					theConfig.getIdToAllowsApiKey().entrySet().iterator().next().getValue();
		} else {
			allowsApiKey = theConfig.getIdToAllowsApiKey().get(myServerId);
		}
		if (!Boolean.TRUE.equals(allowsApiKey)) {
			return null;
		}

		return defaultString(theServletRequest.getParameter("apiKey"));
	}
}
